import Foundation
import FirebaseCore
import FirebaseAuth
import FirebaseFirestore

@objc public class IosFirebaseBridge: NSObject {

    private lazy var auth = Auth.auth()
    private lazy var db = Firestore.firestore()

    // MARK: - Authentication

    @objc public func getCurrentUserId() -> String? {
        return auth.currentUser?.uid
    }

    @objc public func getCurrentUserEmail() -> String? {
        return auth.currentUser?.email
    }

    @objc public func signInWithEmail(
        email: String,
        password: String,
        completion: @escaping (String?, String?) -> Void
    ) {
        auth.signIn(withEmail: email, password: password) { result, error in
            if let error = error {
                completion(nil, error.localizedDescription)
            } else {
                completion(result?.user.uid, nil)
            }
        }
    }

    @objc public func signUpWithEmail(
        email: String,
        password: String,
        completion: @escaping (String?, String?) -> Void
    ) {
        auth.createUser(withEmail: email, password: password) { result, error in
            if let error = error {
                completion(nil, error.localizedDescription)
            } else {
                completion(result?.user.uid, nil)
            }
        }
    }

    @objc public func signOut(completion: @escaping (String?) -> Void) {
        PushTokenManager.shared.unregisterBeforeLogout { [weak self] in
            do {
                try self?.auth.signOut()
                completion(nil)
            } catch let error {
                completion(error.localizedDescription)
            }
        }
    }

    @objc public func addAuthStateListener(
        callback: @escaping (String?) -> Void
    ) -> NSObjectProtocol {
        return auth.addStateDidChangeListener { _, user in
            callback(user?.uid)
        }
    }

#if DEBUG
    /// Diagnostico (#4431): forca refresh do ID token no FirebaseAuth e registra o
    /// `NSError` completo (domain, code, userInfo e `NSUnderlyingErrorKey`) para
    /// distinguir falhas locais do Auth (ex.: code 17999 / `FIRAuthInternalErrorDomain`)
    /// sem afetar builds Release ou o modo smoke-test sem `GoogleService-Info.plist`.
    @objc public func debugProbeIdTokenRefresh(
        completion: ((Bool, String?) -> Void)? = nil
    ) {
        guard FirebaseApp.app() != nil else {
            print("DEBUG [IosFirebaseBridge] FirebaseApp nao configurado (smoke-test mode); probe ignorado.")
            completion?(false, "FirebaseApp not configured")
            return
        }

        guard let user = auth.currentUser else {
            print("DEBUG [IosFirebaseBridge] auth.currentUser == nil; sem sessao ativa para refresh de ID token.")
            completion?(false, "No authenticated user")
            return
        }

        user.getIDTokenForcingRefresh(true) { token, error in
            if let error = error {
                let ns = error as NSError
                let underlyingError = ns.userInfo[NSUnderlyingErrorKey] as? NSError
                let underlyingDescription = underlyingError.map {
                    "domain=\($0.domain) code=\($0.code) userInfo=\($0.userInfo)"
                } ?? String(describing: ns.userInfo[NSUnderlyingErrorKey])
                print(
                    "DEBUG [IosFirebaseBridge] getIDTokenForcingRefresh(true) falhou: " +
                    "domain=\(ns.domain) code=\(ns.code) " +
                    "userInfo=\(ns.userInfo) underlying=\(underlyingDescription)"
                )
                completion?(false, "\(ns.domain) (\(ns.code)): \(ns.localizedDescription)")
            } else {
                print("DEBUG [IosFirebaseBridge] getIDTokenForcingRefresh(true) ok (tokenPresent=\(token != nil)).")
                completion?(true, nil)
            }
        }
    }
#endif

    // MARK: - Firestore

    @objc public func getDocument(
        collection: String,
        documentId: String,
        completion: @escaping ([String: Any]?, String?) -> Void
    ) {
        db.collection(collection).document(documentId).getDocument { snapshot, error in
            if let error = error {
                completion(nil, error.localizedDescription)
            } else {
                completion(snapshot?.data(), nil)
            }
        }
    }

    @objc public func setDocument(
        collection: String,
        documentId: String,
        data: [String: Any],
        merge: Bool,
        completion: @escaping (String?) -> Void
    ) {
        db.collection(collection).document(documentId).setData(data, merge: merge) { error in
            completion(error?.localizedDescription)
        }
    }

    @objc public func updateDocument(
        collection: String,
        documentId: String,
        data: [String: Any],
        completion: @escaping (String?) -> Void
    ) {
        db.collection(collection).document(documentId).updateData(data) { error in
            completion(error?.localizedDescription)
        }
    }

    @objc public func deleteDocument(
        collection: String,
        documentId: String,
        completion: @escaping (String?) -> Void
    ) {
        db.collection(collection).document(documentId).delete { error in
            completion(error?.localizedDescription)
        }
    }

    @objc public func queryDocuments(
        collection: String,
        field: String?,
        value: Any?,
        orderBy: String?,
        limit: Int,
        completion: @escaping ([[String: Any]]?, String?) -> Void
    ) {
        var query: Query = db.collection(collection)

        if let field = field, let value = value {
            query = query.whereField(field, isEqualTo: value)
        }

        if let orderBy = orderBy {
            query = query.order(by: orderBy)
        }

        if limit > 0 {
            query = query.limit(to: limit)
        }

        query.getDocuments { snapshot, error in
            if let error = error {
                completion(nil, error.localizedDescription)
            } else {
                let documents = snapshot?.documents.compactMap { $0.data() } ?? []
                completion(documents, nil)
            }
        }
    }
}
