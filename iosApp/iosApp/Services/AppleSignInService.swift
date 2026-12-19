import Foundation
import UIKit
import AuthenticationServices
import LocalAuthentication
import CryptoKit
import FirebaseCore
import FirebaseAuth
import FirebaseFirestore
import ComposeApp
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

@objc public class AppleSignInService: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {

    private var currentNonce: String?
    private var completionHandler: ((String, String, String?) -> Void)?
    private var fullCompletionHandler: ((String, String, PersonNameComponents?, String?) -> Void)?

    @objc public func signIn(
        completion: @escaping (String, String, String?) -> Void
    ) {
        startAuthorization(
            legacyCompletion: completion,
            detailedCompletion: nil
        )
    }

    public func signInWithNameComponents(
        completion: @escaping (String, String, PersonNameComponents?, String?) -> Void
    ) {
        startAuthorization(
            legacyCompletion: nil,
            detailedCompletion: completion
        )
    }

    private func startAuthorization(
        legacyCompletion: ((String, String, String?) -> Void)?,
        detailedCompletion: ((String, String, PersonNameComponents?, String?) -> Void)?
    ) {
        guard let nonce = randomNonceString() else {
            let errMsg = "Não foi possível gerar o nonce de segurança."
            legacyCompletion?("", "", errMsg)
            detailedCompletion?("", "", nil, errMsg)
            return
        }

        self.completionHandler = legacyCompletion
        self.fullCompletionHandler = detailedCompletion
        currentNonce = nonce

        let request = ASAuthorizationAppleIDProvider().createRequest()
        request.requestedScopes = [.fullName, .email]
        request.nonce = sha256(nonce)

        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        controller.performRequests()
    }

    // MARK: - ASAuthorizationControllerDelegate

    public func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithAuthorization authorization: ASAuthorization
    ) {
        if let appleIDCredential = authorization.credential as? ASAuthorizationAppleIDCredential,
           let idToken = appleIDCredential.identityToken,
           let tokenString = String(data: idToken, encoding: .utf8),
           let nonce = currentNonce {

            let personName = appleIDCredential.fullName
            let formattedName = [
                personName?.givenName,
                personName?.familyName
            ]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
                .joined(separator: " ")

            let resolvedName = formattedName.isEmpty ? nil : formattedName
            completionHandler?(tokenString, nonce, resolvedName)
            fullCompletionHandler?(tokenString, nonce, personName, resolvedName)
        } else {
            let errMsg = "Credenciais da Apple inválidas ou incompletas."
            completionHandler?("", "", errMsg)
            fullCompletionHandler?("", "", nil, errMsg)
        }
        completionHandler = nil
        fullCompletionHandler = nil
        currentNonce = nil
    }

    public func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithError error: Error
    ) {
        completionHandler?("", "", error.localizedDescription)
        fullCompletionHandler?("", "", nil, error.localizedDescription)
        completionHandler = nil
        fullCompletionHandler = nil
        currentNonce = nil
    }

    // MARK: - ASAuthorizationControllerPresentationContextProviding

    public func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        // `UIApplication.windows` está deprecado desde o iOS 15: procura a janela-chave
        // nas cenas conectadas e, sem nenhuma, devolve uma âncora vazia em vez de crashar.
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
        return windows.first { $0.isKeyWindow } ?? windows.first ?? ASPresentationAnchor()
    }

    private static let passkeyRelyingPartyIdentifier = "futebadosparcas.com.br"
    private var activePasskeyCoordinator: NSObject?

    // MARK: - Passkeys Nativos (iOS 16+)

    @objc public func createPasskey(
        optionsJson: String,
        completion: @escaping (String?, String?) -> Void
    ) {
        guard #available(iOS 16.0, *) else {
            DispatchQueue.main.async {
                completion(nil, "Passkeys requerem iOS 16 ou superior.")
            }
            return
        }

        guard let data = optionsJson.data(using: .utf8),
              let options = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            DispatchQueue.main.async {
                completion(nil, "Opções de criação de passkey inválidas.")
            }
            return
        }

        guard let challengeStr = options["challenge"] as? String,
              let challengeData = Self.base64UrlDecode(challengeStr),
              let userDict = options["user"] as? [String: Any],
              let userIdStr = userDict["id"] as? String,
              let userName = userDict["name"] as? String,
              !userName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            DispatchQueue.main.async {
                completion(nil, "Dados obrigatórios ausentes para criar a passkey (challenge, user.id, user.name).")
            }
            return
        }

        guard let userIdData = Self.base64UrlDecode(userIdStr) ?? userIdStr.data(using: .utf8) else {
            DispatchQueue.main.async {
                completion(nil, "Identificador de usuário inválido para criação da passkey.")
            }
            return
        }

        let rpDict = options["rp"] as? [String: Any]
        let rpId = (rpDict?["id"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedRpId = (rpId?.isEmpty == false) ? rpId! : Self.passkeyRelyingPartyIdentifier

        let coordinator = PasskeyAuthCoordinator(mode: .registration) { [weak self] json, error in
            self?.activePasskeyCoordinator = nil
            DispatchQueue.main.async {
                completion(json, error)
            }
        }
        self.activePasskeyCoordinator = coordinator
        coordinator.startRegistration(
            rpId: resolvedRpId,
            challenge: challengeData,
            userName: userName,
            userID: userIdData
        )
    }

    @objc public func getPasskeyAssertion(
        optionsJson: String,
        completion: @escaping (String?, String?) -> Void
    ) {
        guard #available(iOS 16.0, *) else {
            DispatchQueue.main.async {
                completion(nil, "Passkeys requerem iOS 16 ou superior.")
            }
            return
        }

        guard let data = optionsJson.data(using: .utf8),
              let options = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let challengeStr = options["challenge"] as? String,
              let challengeData = Self.base64UrlDecode(challengeStr) else {
            DispatchQueue.main.async {
                completion(nil, "Opções de autenticação com passkey inválidas.")
            }
            return
        }

        let rpId = (options["rpId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedRpId = (rpId?.isEmpty == false) ? rpId! : Self.passkeyRelyingPartyIdentifier

        var allowedCredentialIds: [Data] = []
        if let allowList = options["allowCredentials"] as? [[String: Any]] {
            for item in allowList {
                if let idStr = item["id"] as? String,
                   let idData = Self.base64UrlDecode(idStr) {
                    allowedCredentialIds.append(idData)
                }
            }
        }

        let coordinator = PasskeyAuthCoordinator(mode: .assertion) { [weak self] json, error in
            self?.activePasskeyCoordinator = nil
            DispatchQueue.main.async {
                completion(json, error)
            }
        }
        self.activePasskeyCoordinator = coordinator
        coordinator.startAssertion(
            rpId: resolvedRpId,
            challenge: challengeData,
            allowedCredentialIds: allowedCredentialIds
        )
    }

    // MARK: - Biometria Nativa (Face ID / Touch ID)

    @objc public func authenticateWithBiometrics(
        reason: String,
        completion: @escaping (Bool, String?) -> Void
    ) {
        let context = LAContext()
        context.localizedFallbackTitle = ""
        var authError: NSError?

        guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &authError) else {
            let msg = authError?.localizedDescription ?? "Face ID / Touch ID não está disponível neste dispositivo."
            DispatchQueue.main.async {
                completion(false, msg)
            }
            return
        }

        let resolvedReason = reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "Confirme sua identidade para acessar a segurança da conta."
            : reason

        context.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: resolvedReason) { success, evaluateError in
            DispatchQueue.main.async {
                if success {
                    completion(true, nil)
                } else {
                    let nsError = evaluateError as NSError?
                    if let code = nsError?.code,
                       code == LAError.userCancel.rawValue ||
                       code == LAError.appCancel.rawValue ||
                       code == LAError.systemCancel.rawValue {
                        completion(false, "CANCELLED")
                    } else {
                        completion(false, evaluateError?.localizedDescription ?? "Falha na autenticação biométrica.")
                    }
                }
            }
        }
    }

    fileprivate static func base64UrlDecode(_ input: String) -> Data? {
        var base64 = input
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = base64.count % 4
        if remainder > 0 {
            base64 += String(repeating: "=", count: 4 - remainder)
        }
        return Data(base64Encoded: base64)
    }

    fileprivate static func base64UrlEncode(_ data: Data) -> String {
        return data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    // MARK: - Helpers

    private func randomNonceString(length: Int = 32) -> String? {
        guard length > 0 else { return nil }
        let charset: [Character] = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVXYZabcdefghijklmnopqrstuvwxyz-._")
        var result = ""
        var remainingLength = length

        while remainingLength > 0 {
            var randoms: [UInt8] = []
            randoms.reserveCapacity(16)
            for _ in 0 ..< 16 {
                var random: UInt8 = 0
                let errorCode = SecRandomCopyBytes(kSecRandomDefault, 1, &random)
                if errorCode != errSecSuccess {
                    return nil
                }
                randoms.append(random)
            }

            for random in randoms {
                if remainingLength == 0 {
                    break
                }

                if random < charset.count {
                    result.append(charset[Int(random)])
                    remainingLength -= 1
                }
            }
        }

        return result
    }

    private func sha256(_ input: String) -> String {
        let inputData = Data(input.utf8)
        let hashedData = SHA256.hash(data: inputData)
        let hashString = hashedData.compactMap {
            String(format: "%02x", $0)
        }.joined()

        return hashString
    }
}

@available(iOS 16.0, *)
private final class PasskeyAuthCoordinator: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    enum Mode {
        case registration
        case assertion
    }

    private let mode: Mode
    private let completion: (String?, String?) -> Void

    init(mode: Mode, completion: @escaping (String?, String?) -> Void) {
        self.mode = mode
        self.completion = completion
        super.init()
    }

    func startRegistration(
        rpId: String,
        challenge: Data,
        userName: String,
        userID: Data
    ) {
        let provider = ASAuthorizationPlatformPublicKeyCredentialProvider(relyingPartyIdentifier: rpId)
        let request = provider.createCredentialRegistrationRequest(
            challenge: challenge,
            name: userName,
            userID: userID
        )
        request.userVerificationPreference = .preferred

        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        DispatchQueue.main.async {
            controller.performRequests()
        }
    }

    func startAssertion(
        rpId: String,
        challenge: Data,
        allowedCredentialIds: [Data]
    ) {
        let provider = ASAuthorizationPlatformPublicKeyCredentialProvider(relyingPartyIdentifier: rpId)
        let request = provider.createCredentialAssertionRequest(challenge: challenge)
        request.userVerificationPreference = .preferred
        if !allowedCredentialIds.isEmpty {
            request.allowedCredentials = allowedCredentialIds.map {
                ASAuthorizationPlatformPublicKeyCredentialDescriptor(credentialID: $0)
            }
        }

        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        DispatchQueue.main.async {
            controller.performRequests()
        }
    }

    func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithAuthorization authorization: ASAuthorization
    ) {
        switch mode {
        case .registration:
            guard let credential = authorization.credential as? ASAuthorizationPlatformPublicKeyCredentialRegistration,
                  let attestationObject = credential.rawAttestationObject else {
                completion(nil, "Resposta de registro de passkey incompleta.")
                return
            }
            let credentialIdB64 = AppleSignInService.base64UrlEncode(credential.credentialID)
            let clientDataB64 = AppleSignInService.base64UrlEncode(credential.rawClientDataJSON)
            let attestationB64 = AppleSignInService.base64UrlEncode(attestationObject)
            let payload: [String: Any] = [
                "id": credentialIdB64,
                "rawId": credentialIdB64,
                "type": "public-key",
                "authenticatorAttachment": "platform",
                "clientExtensionResults": [String: Any](),
                "response": [
                    "attestationObject": attestationB64,
                    "clientDataJSON": clientDataB64,
                    "transports": ["internal"]
                ]
            ]
            finishWithJson(payload)

        case .assertion:
            guard let credential = authorization.credential as? ASAuthorizationPlatformPublicKeyCredentialAssertion,
                  let authenticatorData = credential.rawAuthenticatorData,
                  let signature = credential.signature else {
                completion(nil, "Resposta de autenticação com passkey incompleta.")
                return
            }
            let credentialIdB64 = AppleSignInService.base64UrlEncode(credential.credentialID)
            let clientDataB64 = AppleSignInService.base64UrlEncode(credential.rawClientDataJSON)
            let authDataB64 = AppleSignInService.base64UrlEncode(authenticatorData)
            let signatureB64 = AppleSignInService.base64UrlEncode(signature)

            var responseDict: [String: Any] = [
                "authenticatorData": authDataB64,
                "clientDataJSON": clientDataB64,
                "signature": signatureB64
            ]
            if let userID = credential.userID, !userID.isEmpty {
                responseDict["userHandle"] = AppleSignInService.base64UrlEncode(userID)
            }

            let payload: [String: Any] = [
                "id": credentialIdB64,
                "rawId": credentialIdB64,
                "type": "public-key",
                "authenticatorAttachment": "platform",
                "clientExtensionResults": [String: Any](),
                "response": responseDict
            ]
            finishWithJson(payload)
        }
    }

    func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithError error: Error
    ) {
        let nsError = error as NSError
        if nsError.domain == ASAuthorizationError.errorDomain &&
           nsError.code == ASAuthorizationError.canceled.rawValue {
            completion(nil, "CANCELLED")
            return
        }
        completion(nil, error.localizedDescription)
    }

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
        return windows.first { $0.isKeyWindow } ?? windows.first ?? ASPresentationAnchor()
    }

    private func finishWithJson(_ payload: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: payload),
              let jsonString = String(data: data, encoding: .utf8) else {
            completion(nil, "Não foi possível serializar a credencial WebAuthn.")
            return
        }
        completion(jsonString, nil)
    }
}

/// Ponte nativa iOS para Sign in with Apple (ASAuthorizationAppleIDProvider + Firebase Auth),
/// Google Sign-In (GIDSignIn / Firebase OAuthProvider), gerenciamento Multi-Account
/// (link, unlink, reautenticação in-place e unificação de colisão) e controle de tela acesa.
public final class SocialAuthService: NSObject, SocialAuthBridge {
    public static let shared = SocialAuthService()

    private static let primaryProviderIds: Set<String> = ["password", "google.com", "apple.com"]

    private let appleSignIn = AppleSignInService()
    private var pendingCollisionCredential: AuthCredential?

    public var appleSignInAvailable: Bool {
        FirebaseApp.app() != nil
    }

    public var googleSignInAvailable: Bool {
        FirebaseApp.app() != nil
    }

    public var hasPendingCollisionCredential: Bool {
        pendingCollisionCredential != nil
    }

    public var passkeysAvailable: Bool {
        if #available(iOS 16.0, *) {
            return FirebaseApp.app() != nil
        }
        return false
    }

    public var biometricsAvailable: Bool {
        let context = LAContext()
        var error: NSError?
        return context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error)
    }

    // MARK: - Passkeys, Biometria & Custom Token

    public func createPasskey(
        optionsJson: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        appleSignIn.createPasskey(optionsJson: optionsJson) { responseJson, errorMessage in
            if let responseJson = responseJson, !responseJson.isEmpty {
                onResult(.success, responseJson)
            } else if errorMessage == "CANCELLED" {
                onResult(.cancelled, nil)
            } else {
                onResult(.failed, errorMessage ?? "Não foi possível criar a passkey.")
            }
        }
    }

    public func authenticateWithPasskey(
        optionsJson: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        appleSignIn.getPasskeyAssertion(optionsJson: optionsJson) { responseJson, errorMessage in
            if let responseJson = responseJson, !responseJson.isEmpty {
                onResult(.success, responseJson)
            } else if errorMessage == "CANCELLED" {
                onResult(.cancelled, nil)
            } else {
                onResult(.failed, errorMessage ?? "Não foi possível autenticar com passkey.")
            }
        }
    }

    public func authenticateWithBiometrics(
        reason: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        appleSignIn.authenticateWithBiometrics(reason: reason) { success, errorMessage in
            if success {
                onResult(.success, nil)
            } else if errorMessage == "CANCELLED" {
                onResult(.cancelled, nil)
            } else {
                onResult(.failed, errorMessage ?? "Falha na verificação biométrica.")
            }
        }
    }

    public func signInWithCustomToken(
        customToken: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        let token = customToken.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !token.isEmpty else {
            DispatchQueue.main.async {
                onResult(.failed, "Token de autenticação vazio.")
            }
            return
        }
        Auth.auth().signIn(withCustomToken: token) { [weak self] _, error in
            DispatchQueue.main.async {
                if let error = error {
                    let message = self?.mapAuthError(error, collidingCredential: nil) ?? error.localizedDescription
                    onResult(.failed, message)
                } else {
                    onResult(.success, nil)
                }
            }
        }
    }

    // MARK: - Login Social

    public func signInWithApple(onResult: @escaping (SocialAuthOutcome, String?) -> Void) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }

        appleSignIn.signInWithNameComponents { [weak self] tokenString, rawNonce, fullNameComponents, fullNameOrError in
            guard let self = self else { return }
            if tokenString.isEmpty || rawNonce.isEmpty {
                let message = fullNameOrError ?? "Falha na autenticação com a Apple."
                let isCancel = self.isAppleCancellation(message)
                DispatchQueue.main.async {
                    onResult(isCancel ? .cancelled : .failed, isCancel ? nil : message)
                }
                return
            }

            let credential = OAuthProvider.appleCredential(
                withIDToken: tokenString,
                rawNonce: rawNonce,
                fullName: fullNameComponents
            )
            Auth.auth().signIn(with: credential) { authResult, error in
                if let error = error {
                    DispatchQueue.main.async {
                        onResult(.failed, self.mapAuthError(error, collidingCredential: nil))
                    }
                    return
                }

                // A Apple só envia o nome completo no 1º login: preserva no Firebase Auth E em users/{uid}.
                if let user = authResult?.user,
                   let formattedName = fullNameOrError?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !formattedName.isEmpty {
                    self.persistAppleUserNameIfNeeded(user: user, formattedName: formattedName) {
                        DispatchQueue.main.async {
                            onResult(.success, nil)
                        }
                    }
                    return
                }

                DispatchQueue.main.async {
                    onResult(.success, nil)
                }
            }
        }
    }

    public func signInWithGoogle(onResult: @escaping (SocialAuthOutcome, String?) -> Void) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }

        acquireGoogleCredential { [weak self] credential, outcome, errorMessage in
            guard let self = self else { return }
            guard outcome == .success, let credential = credential else {
                DispatchQueue.main.async {
                    onResult(outcome, errorMessage)
                }
                return
            }

            Auth.auth().signIn(with: credential) { _, authError in
                DispatchQueue.main.async {
                    if let authError = authError {
                        onResult(.failed, self.mapAuthError(authError, collidingCredential: nil))
                    } else {
                        onResult(.success, nil)
                    }
                }
            }
        }
    }

    // MARK: - Multi-Account (Provedores vinculados, Link, Unlink, Reauth & Merge)

    public func getLinkedProviders() -> [LinkedProviderInfo] {
        guard FirebaseApp.app() != nil,
              let currentUser = Auth.auth().currentUser else {
            return []
        }
        return currentUser.providerData.map { info in
            LinkedProviderInfo(
                providerId: info.providerID,
                email: info.email,
                phoneNumber: info.phoneNumber,
                displayName: info.displayName
            )
        }
    }

    public func getCurrentUserEmail() -> String? {
        guard FirebaseApp.app() != nil,
              let currentUser = Auth.auth().currentUser else {
            return nil
        }
        if let primaryEmail = currentUser.email?.trimmingCharacters(in: .whitespacesAndNewlines),
           !primaryEmail.isEmpty {
            return primaryEmail
        }
        return currentUser.providerData
            .compactMap { $0.email?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }

    public func linkWithApple(onResult: @escaping (SocialAuthOutcome, String?) -> Void) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }

        appleSignIn.signInWithNameComponents { [weak self] tokenString, rawNonce, fullNameComponents, fullNameOrError in
            guard let self = self else { return }
            if tokenString.isEmpty || rawNonce.isEmpty {
                let message = fullNameOrError ?? "Falha na autenticação com a Apple."
                let isCancel = self.isAppleCancellation(message)
                DispatchQueue.main.async {
                    onResult(isCancel ? .cancelled : .failed, isCancel ? nil : message)
                }
                return
            }

            let credential = OAuthProvider.appleCredential(
                withIDToken: tokenString,
                rawNonce: rawNonce,
                fullName: fullNameComponents
            )
            currentUser.link(with: credential) { authResult, error in
                if let error = error {
                    let mapped = self.mapAuthError(error, collidingCredential: credential)
                    DispatchQueue.main.async {
                        onResult(.failed, mapped)
                    }
                    return
                }

                self.pendingCollisionCredential = nil
                let linkedUser = authResult?.user ?? currentUser
                if let formattedName = fullNameOrError?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !formattedName.isEmpty {
                    self.persistAppleUserNameIfNeeded(user: linkedUser, formattedName: formattedName) {
                        DispatchQueue.main.async {
                            onResult(.success, nil)
                        }
                    }
                    return
                }

                DispatchQueue.main.async {
                    onResult(.success, nil)
                }
            }
        }
    }

    public func linkWithGoogle(onResult: @escaping (SocialAuthOutcome, String?) -> Void) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }

        acquireGoogleCredential { [weak self] credential, outcome, errorMessage in
            guard let self = self else { return }
            guard outcome == .success, let credential = credential else {
                DispatchQueue.main.async {
                    onResult(outcome, errorMessage)
                }
                return
            }

            currentUser.link(with: credential) { _, error in
                DispatchQueue.main.async {
                    if let error = error {
                        onResult(.failed, self.mapAuthError(error, collidingCredential: credential))
                    } else {
                        self.pendingCollisionCredential = nil
                        onResult(.success, nil)
                    }
                }
            }
        }
    }

    public func linkEmailPassword(
        password: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }
        guard let email = getCurrentUserEmail(), !email.isEmpty else {
            DispatchQueue.main.async {
                onResult(.failed, "Sua conta não possui um endereço de e-mail disponível para definir senha.")
            }
            return
        }
        let trimmedPassword = password.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmedPassword.count >= 6 else {
            DispatchQueue.main.async {
                onResult(.failed, "A senha deve ter pelo menos 6 caracteres.")
            }
            return
        }

        let credential = EmailAuthProvider.credential(withEmail: email, password: trimmedPassword)
        currentUser.link(with: credential) { [weak self] _, error in
            DispatchQueue.main.async {
                if let error = error {
                    let msg = self?.mapAuthError(error, collidingCredential: credential) ?? error.localizedDescription
                    onResult(.failed, msg)
                } else {
                    self?.pendingCollisionCredential = nil
                    onResult(.success, nil)
                }
            }
        }
    }

    public func unlinkProvider(
        providerId: String,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }

        let cleanProviderId = providerId.trimmingCharacters(in: .whitespacesAndNewlines)
        let linkedPrimaryProviders = Set(currentUser.providerData.map { $0.providerID })
            .intersection(Self.primaryProviderIds)

        if Self.primaryProviderIds.contains(cleanProviderId) && linkedPrimaryProviders.count <= 1 {
            DispatchQueue.main.async {
                onResult(
                    .failed,
                    "Não é possível remover seu único método principal de acesso. Conecte outro método (Google, Apple ou Senha) antes de desvincular."
                )
            }
            return
        }

        currentUser.unlink(fromProvider: cleanProviderId) { [weak self] _, error in
            DispatchQueue.main.async {
                if let error = error {
                    let msg = self?.mapAuthError(error, collidingCredential: nil) ?? error.localizedDescription
                    onResult(.failed, msg)
                } else {
                    onResult(.success, nil)
                }
            }
        }
    }

    public func reauthenticateWithProvider(
        providerId: String,
        password: String?,
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }

        let cleanProvider = providerId.trimmingCharacters(in: .whitespacesAndNewlines)
        switch cleanProvider {
        case "password":
            guard let email = getCurrentUserEmail(), !email.isEmpty else {
                DispatchQueue.main.async {
                    onResult(.failed, "E-mail não encontrado para reautenticação por senha.")
                }
                return
            }
            guard let pwd = password, !pwd.isEmpty else {
                DispatchQueue.main.async {
                    onResult(.failed, "Informe sua senha atual para confirmar.")
                }
                return
            }
            let credential = EmailAuthProvider.credential(withEmail: email, password: pwd)
            currentUser.reauthenticate(with: credential) { [weak self] _, error in
                DispatchQueue.main.async {
                    if let error = error {
                        onResult(.failed, self?.mapAuthError(error, collidingCredential: nil) ?? error.localizedDescription)
                    } else {
                        onResult(.success, nil)
                    }
                }
            }

        case "apple.com":
            appleSignIn.signInWithNameComponents { [weak self] tokenString, rawNonce, fullNameComponents, fullNameOrError in
                guard let self = self else { return }
                if tokenString.isEmpty || rawNonce.isEmpty {
                    let message = fullNameOrError ?? "Falha na confirmação com a Apple."
                    let isCancel = self.isAppleCancellation(message)
                    DispatchQueue.main.async {
                        onResult(isCancel ? .cancelled : .failed, isCancel ? nil : message)
                    }
                    return
                }
                let credential = OAuthProvider.appleCredential(
                    withIDToken: tokenString,
                    rawNonce: rawNonce,
                    fullName: fullNameComponents
                )
                currentUser.reauthenticate(with: credential) { _, error in
                    DispatchQueue.main.async {
                        if let error = error {
                            onResult(.failed, self.mapAuthError(error, collidingCredential: nil))
                        } else {
                            onResult(.success, nil)
                        }
                    }
                }
            }

        case "google.com":
            acquireGoogleCredential { [weak self] credential, outcome, errorMessage in
                guard let self = self else { return }
                guard outcome == .success, let credential = credential else {
                    DispatchQueue.main.async {
                        onResult(outcome, errorMessage)
                    }
                    return
                }
                currentUser.reauthenticate(with: credential) { _, error in
                    DispatchQueue.main.async {
                        if let error = error {
                            onResult(.failed, self.mapAuthError(error, collidingCredential: nil))
                        } else {
                            onResult(.success, nil)
                        }
                    }
                }
            }

        default:
            DispatchQueue.main.async {
                onResult(.failed, "Método de reautenticação não suportado: \(cleanProvider).")
            }
        }
    }

    public func claimCollidingCredentialForMerge(
        onResult: @escaping (SocialAuthOutcome, String?) -> Void
    ) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }
        guard let currentUser = Auth.auth().currentUser else {
            DispatchQueue.main.async {
                onResult(.failed, "Sessão expirada. Faça login novamente.")
            }
            return
        }
        guard let collisionCredential = pendingCollisionCredential else {
            DispatchQueue.main.async {
                onResult(.failed, "Nenhuma credencial pendente para unificação. Tente vincular novamente.")
            }
            return
        }

        currentUser.getIDTokenForcingRefresh(true) { [weak self] sourceIdToken, tokenError in
            guard let self = self else { return }
            if let tokenError = tokenError {
                DispatchQueue.main.async {
                    onResult(.failed, tokenError.localizedDescription)
                }
                return
            }
            guard let sourceIdToken = sourceIdToken, !sourceIdToken.isEmpty else {
                DispatchQueue.main.async {
                    onResult(.failed, "Não foi possível obter o token da sessão atual.")
                }
                return
            }

            Auth.auth().signIn(with: collisionCredential) { authResult, signInError in
                if let signInError = signInError {
                    DispatchQueue.main.async {
                        onResult(.failed, self.mapAuthError(signInError, collidingCredential: nil))
                    }
                    return
                }
                self.pendingCollisionCredential = nil
                guard let targetUser = authResult?.user else {
                    DispatchQueue.main.async {
                        onResult(.success, sourceIdToken)
                    }
                    return
                }
                targetUser.getIDTokenForcingRefresh(true) { _, _ in
                    DispatchQueue.main.async {
                        onResult(.success, sourceIdToken)
                    }
                }
            }
        }
    }

    public func setIdleTimerDisabled(disabled: Bool) {
        DispatchQueue.main.async {
            UIApplication.shared.isIdleTimerDisabled = disabled
        }
    }

    // MARK: - Private Helpers

    private func isAppleCancellation(_ message: String) -> Bool {
        let lower = message.lowercased()
        return lower.contains("cancel") || lower.contains("1001")
    }

    private func persistAppleUserNameIfNeeded(
        user: FirebaseAuth.User,
        formattedName: String,
        completion: @escaping () -> Void
    ) {
        let cleanName = formattedName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanName.isEmpty else {
            completion()
            return
        }

        let group = DispatchGroup()

        if (user.displayName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            group.enter()
            let changeReq = user.createProfileChangeRequest()
            changeReq.displayName = cleanName
            changeReq.commitChanges { _ in
                group.leave()
            }
        }

        let userRef = Firestore.firestore().collection("users").document(user.uid)
        group.enter()
        userRef.getDocument { snapshot, _ in
            if let snapshot = snapshot, snapshot.exists {
                let existingName = (snapshot.data()?["name"] as? String ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if existingName.isEmpty {
                    userRef.updateData(["name": cleanName]) { _ in
                        group.leave()
                    }
                    return
                }
                group.leave()
            } else {
                group.leave()
                // Caso onUserCreated ainda esteja criando users/{uid} em background,
                // faz uma verificação tardia segura sem criar documento incompleto.
                let targetUid = user.uid
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                    guard Auth.auth().currentUser?.uid == targetUid else { return }
                    userRef.getDocument { delayedSnap, _ in
                        guard let delayedSnap = delayedSnap, delayedSnap.exists else { return }
                        let delayedName = (delayedSnap.data()?["name"] as? String ?? "")
                            .trimmingCharacters(in: .whitespacesAndNewlines)
                        if delayedName.isEmpty {
                            userRef.updateData(["name": cleanName])
                        }
                    }
                }
            }
        }

        group.notify(queue: .main) {
            completion()
        }
    }

    private func acquireGoogleCredential(
        completion: @escaping (AuthCredential?, SocialAuthOutcome, String?) -> Void
    ) {
#if canImport(GoogleSignIn)
        if let clientID = FirebaseApp.app()?.options.clientID,
           let rootVC = topViewController() {
            GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
            GIDSignIn.sharedInstance.signIn(withPresenting: rootVC) { signInResult, error in
                if let error = error {
                    let nsError = error as NSError
                    let isCancel = nsError.code == GIDSignInError.canceled.rawValue
                    completion(nil, isCancel ? .cancelled : .failed, isCancel ? nil : error.localizedDescription)
                    return
                }

                guard let idToken = signInResult?.user.idToken?.tokenString,
                      let accessToken = signInResult?.user.accessToken.tokenString else {
                    completion(nil, .failed, "Credencial do Google incompleta.")
                    return
                }

                let credential = GoogleAuthProvider.credential(
                    withIDToken: idToken,
                    accessToken: accessToken
                )
                completion(credential, .success, nil)
            }
            return
        }
#endif

        let provider = OAuthProvider(providerID: "google.com")
        provider.scopes = ["email", "profile"]
        provider.customParameters = ["prompt": "select_account"]
        provider.getCredentialWith(nil) { credential, error in
            if let error = error {
                let isCancel = error.localizedDescription.lowercased().contains("cancel")
                completion(nil, isCancel ? .cancelled : .failed, isCancel ? nil : error.localizedDescription)
                return
            }
            guard let credential = credential else {
                completion(nil, .failed, "Não foi possível obter credenciais do Google.")
                return
            }
            completion(credential, .success, nil)
        }
    }

    private func mapAuthError(_ error: Error, collidingCredential: AuthCredential?) -> String {
        let nsError = error as NSError
        let errorName = nsError.userInfo["FIRAuthErrorUserInfoNameKey"] as? String ?? ""
        let lowerDesc = nsError.localizedDescription.lowercased()

        let isCredentialCollision =
            (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.credentialAlreadyInUse.rawValue) ||
            (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.emailAlreadyInUse.rawValue) ||
            errorName == "ERROR_CREDENTIAL_ALREADY_IN_USE" ||
            errorName == "ERROR_EMAIL_ALREADY_IN_USE" ||
            lowerDesc.contains("already associated with a different user account")

        if isCredentialCollision {
            if let collidingCredential = collidingCredential {
                self.pendingCollisionCredential = collidingCredential
            }
            return "CREDENTIAL_ALREADY_IN_USE: Esta conta já está vinculada a outro perfil."
        }

        if (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.providerAlreadyLinked.rawValue) ||
           errorName == "ERROR_PROVIDER_ALREADY_LINKED" {
            return "Este método de acesso já está vinculado à sua conta."
        }

        if (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.requiresRecentLogin.rawValue) ||
           errorName == "ERROR_REQUIRES_RECENT_LOGIN" {
            return "REQUIRES_RECENT_LOGIN: Por segurança, confirme seu login recente antes de alterar este vínculo."
        }

        if (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.wrongPassword.rawValue) ||
           (nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.invalidCredential.rawValue) ||
           errorName == "ERROR_WRONG_PASSWORD" {
            return "Credenciais inválidas. Confira os dados informados e tente novamente."
        }

        return error.localizedDescription
    }

    private func topViewController() -> UIViewController? {
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
        let root = (windows.first { $0.isKeyWindow } ?? windows.first)?.rootViewController
        var current = root
        while let presented = current?.presentedViewController {
            current = presented
        }
        return current
    }
}
