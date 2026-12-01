import Foundation
import FirebaseAuth
import FirebaseFunctions

protocol PushTokenCalling {
    func call(
        name: String,
        data: [String: Any],
        completion: @escaping (Error?) -> Void
    )
}

final class FirebasePushTokenCaller: PushTokenCalling {
    private let functions = Functions.functions(region: "southamerica-east1")

    func call(
        name: String,
        data: [String: Any],
        completion: @escaping (Error?) -> Void
    ) {
        functions.httpsCallable(name).call(data) { _, error in completion(error) }
    }
}

/// Mantém o token FCM sincronizado com o registro privado. Operações são
/// serializadas e recebem uma sequência monotônica persistente; o backend pode
/// assim ignorar callbacks atrasados depois de troca de conta ou logout.
final class PushTokenManager {
    static let shared = PushTokenManager()

    private enum Keys {
        static let deviceId = "push.installation.device-id"
        static let sequence = "push.installation.sequence"
        static let legacyToken = "push.installation.fcm-token"
    }

    private enum Kind {
        case register(token: String, attempt: Int)
        case unregister(token: String?, completion: (Bool) -> Void)
    }

    private struct Operation {
        let id = UUID()
        let sequence: Int64
        let kind: Kind
    }

    private enum OperationTimeout: Error { case elapsed }

    private struct CallWork {
        let name: String
        let payload: [String: Any]
        let operation: Operation
    }

    private enum FinishFollowUp {
        case retry(delay: TimeInterval, token: String, sequence: Int64, attempt: Int)
        case unregister((Bool) -> Void, Bool)
    }

    private let queue = DispatchQueue(label: "com.futebadosparcas.push-token-manager")
    private let caller: PushTokenCalling
    private let defaults: UserDefaults
    private let secureStore: PushTokenSecureStoring
    private let currentUserId: () -> String?
    private let scheduleRetry: (TimeInterval, @escaping () -> Void) -> Void
    private let scheduleTimeout: (TimeInterval, @escaping () -> Void) -> Void
    private let requestTimeout: TimeInterval
    private let logoutTimeout: TimeInterval
    private var authListener: AuthStateDidChangeListenerHandle?
    private var pending: [Operation] = []
    private var active: Operation?

    init(
        caller: PushTokenCalling = FirebasePushTokenCaller(),
        defaults: UserDefaults = .standard,
        secureStore: PushTokenSecureStoring = KeychainPushTokenStore(),
        currentUserId: @escaping () -> String? = { Auth.auth().currentUser?.uid },
        scheduleRetry: @escaping (TimeInterval, @escaping () -> Void) -> Void = PushTokenManager.schedule,
        scheduleTimeout: @escaping (TimeInterval, @escaping () -> Void) -> Void = PushTokenManager.schedule,
        requestTimeout: TimeInterval = 10.0,
        logoutTimeout: TimeInterval = 2.0
    ) {
        self.caller = caller
        self.defaults = defaults
        self.secureStore = secureStore
        self.currentUserId = currentUserId
        self.scheduleRetry = scheduleRetry
        self.scheduleTimeout = scheduleTimeout
        self.requestTimeout = requestTimeout
        self.logoutTimeout = logoutTimeout
        migrateLegacyTokenIfNeeded()
    }

    func start() {
        let alreadyStarted = queue.sync { authListener != nil }
        guard !alreadyStarted else { return }
        let handle = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            self?.handleAuthStateChanged(isAuthenticated: user != nil)
        }
        queue.sync {
            if authListener == nil {
                authListener = handle
            }
        }
    }

    func handleAuthStateChanged(isAuthenticated: Bool) {
        let work: CallWork? = queue.sync {
            guard isAuthenticated, let token = secureStore.token else { return nil }
            return enqueueRegistrationLocked(token: token, sequence: nextSequenceLocked())
        }
        if let work { dispatch(work) }
    }

    func didReceiveRegistrationToken(_ token: String?) {
        guard let normalized = token?.trimmingCharacters(in: .whitespacesAndNewlines),
              !normalized.isEmpty else { return }
        let work: CallWork? = queue.sync {
            secureStore.save(token: normalized)
            return enqueueRegistrationLocked(token: normalized, sequence: nextSequenceLocked())
        }
        if let work { dispatch(work) }
    }

    /// Enfileira a revogação enquanto Auth ainda existe e sempre libera o
    /// logout em até `logoutTimeout`, inclusive quando o SDK não chama callback.
    func unregisterBeforeLogout(completion: @escaping () -> Void) {
        let stateQueue = queue
        var completed = false
        let finishLogout: () -> Void = {
            let shouldComplete = stateQueue.sync { () -> Bool in
                guard !completed else { return false }
                completed = true
                return true
            }
            if shouldComplete { completion() }
        }

        let enqueued: (accepted: Bool, work: CallWork?) = queue.sync {
            guard currentUserId() != nil else { return (false, nil) }

            let sequence = nextSequenceLocked()
            let token = secureStore.token
            pending.removeAll { operation in
                if case .register = operation.kind { return true }
                return false
            }

            pending.append(
                Operation(
                    sequence: sequence,
                    kind: .unregister(token: token) { _ in
                        finishLogout()
                    }
                )
            )
            return (true, processNextLocked())
        }

        guard enqueued.accepted else {
            completion()
            return
        }

        if let work = enqueued.work {
            dispatch(work)
        }
        scheduleTimeout(logoutTimeout) {
            let timedOut = stateQueue.sync { !completed }
            if timedOut { NSLog("Push token unregister timed out; continuing secure logout") }
            finishLogout()
        }
    }

    private func enqueueRegistrationLocked(token: String, sequence: Int64) -> CallWork? {
        guard currentUserId() != nil, secureStore.token == token else { return nil }
        pending.append(Operation(sequence: sequence, kind: .register(token: token, attempt: 0)))
        return processNextLocked()
    }

    private func processNextLocked() -> CallWork? {
        guard active == nil, !pending.isEmpty else { return nil }
        let operation = pending.removeFirst()
        active = operation

        let name: String
        var payload: [String: Any] = [
            "deviceId": deviceIdLocked,
            "sequence": operation.sequence,
        ]
        switch operation.kind {
        case let .register(token, _):
            name = "registerPushToken"
            payload["token"] = token
            payload["platform"] = "ios"
        case let .unregister(token, _):
            name = "unregisterPushToken"
            if let token { payload["token"] = token }
        }

        return CallWork(name: name, payload: payload, operation: operation)
    }

    private func dispatch(_ work: CallWork) {
        caller.call(name: work.name, data: work.payload) { [weak self] error in
            self?.finish(operation: work.operation, error: error)
        }
        scheduleTimeout(requestTimeout) { [weak self] in
            self?.finish(operation: work.operation, error: OperationTimeout.elapsed)
        }
    }

    private func finish(operation: Operation, error: Error?) {
        let outcome: (followUp: FinishFollowUp?, nextWork: CallWork?) = queue.sync {
            guard active?.id == operation.id else { return (nil, nil) }
            active = nil

            let followUp: FinishFollowUp?
            switch operation.kind {
            case let .register(token, attempt):
                if error != nil,
                   attempt < 5,
                   secureStore.token == token,
                   currentSequenceLocked == operation.sequence {
                    let delay = min(pow(2.0, Double(attempt)), 16.0)
                    followUp = .retry(
                        delay: delay,
                        token: token,
                        sequence: operation.sequence,
                        attempt: attempt + 1
                    )
                } else {
                    followUp = nil
                }
            case let .unregister(_, completion):
                followUp = .unregister(completion, error == nil)
            }

            return (followUp, processNextLocked())
        }

        switch outcome.followUp {
        case let .retry(delay, token, sequence, attempt):
            scheduleRetry(delay) { [weak self] in
                guard let self else { return }
                let retryWork: CallWork? = self.queue.sync {
                    guard self.secureStore.token == token,
                          self.currentSequenceLocked == sequence,
                          self.currentUserId() != nil else { return nil }
                    self.pending.append(
                        Operation(
                            sequence: sequence,
                            kind: .register(token: token, attempt: attempt)
                        )
                    )
                    return self.processNextLocked()
                }
                if let retryWork { self.dispatch(retryWork) }
            }
        case let .unregister(completion, success):
            completion(success)
        case nil:
            break
        }

        if let nextWork = outcome.nextWork {
            dispatch(nextWork)
        }
    }

    private var deviceIdLocked: String {
        if let existing = defaults.string(forKey: Keys.deviceId), !existing.isEmpty {
            return existing
        }
        let generated = UUID().uuidString.lowercased()
        defaults.set(generated, forKey: Keys.deviceId)
        return generated
    }

    private var currentSequenceLocked: Int64 {
        max(0, Int64(defaults.integer(forKey: Keys.sequence)))
    }

    private func nextSequenceLocked() -> Int64 {
        let next = currentSequenceLocked == Int64.max ? 1 : currentSequenceLocked + 1
        defaults.set(next, forKey: Keys.sequence)
        return next
    }

    private func migrateLegacyTokenIfNeeded() {
        guard secureStore.token == nil,
              let legacy = defaults.string(forKey: Keys.legacyToken),
              !legacy.isEmpty else { return }
        secureStore.save(token: legacy)
        defaults.removeObject(forKey: Keys.legacyToken)
    }

    private static func schedule(delay: TimeInterval, work: @escaping () -> Void) {
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
    }
}
