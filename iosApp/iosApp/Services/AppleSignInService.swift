import Foundation
import UIKit
import AuthenticationServices
import CryptoKit
import FirebaseCore
import FirebaseAuth
import ComposeApp
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

@objc public class AppleSignInService: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {

    private var currentNonce: String?
    private var completionHandler: ((String, String, String?) -> Void)?

    @objc public func signIn(
        completion: @escaping (String, String, String?) -> Void
    ) {
        guard let nonce = randomNonceString() else {
            completion("", "", "Não foi possível gerar o nonce de segurança.")
            return
        }

        self.completionHandler = completion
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

            let fullName = [
                appleIDCredential.fullName?.givenName,
                appleIDCredential.fullName?.familyName
            ].compactMap { $0 }.joined(separator: " ")

            completionHandler?(tokenString, nonce, fullName.isEmpty ? nil : fullName)
        } else {
            completionHandler?("", "", "Credenciais da Apple inválidas ou incompletas.")
        }
        completionHandler = nil
        currentNonce = nil
    }

    public func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithError error: Error
    ) {
        completionHandler?("", "", error.localizedDescription)
        completionHandler = nil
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

/// Ponte nativa iOS para Sign in with Apple (ASAuthorizationAppleIDProvider + Firebase Auth)
/// e Google Sign-In (GIDSignIn / Firebase OAuthProvider), garantindo mesma identidade UID
/// sincronizada entre iOS, Android e Web.
public final class SocialAuthService: NSObject, SocialAuthBridge {
    public static let shared = SocialAuthService()

    private let appleSignIn = AppleSignInService()

    public var appleSignInAvailable: Bool {
        FirebaseApp.app() != nil
    }

    public var googleSignInAvailable: Bool {
        FirebaseApp.app() != nil
    }

    public func signInWithApple(onResult: @escaping (SocialAuthOutcome, String?) -> Void) {
        guard FirebaseApp.app() != nil else {
            DispatchQueue.main.async {
                onResult(.failed, "Firebase não configurado neste ambiente.")
            }
            return
        }

        appleSignIn.signIn { tokenString, rawNonce, fullNameOrError in
            if tokenString.isEmpty || rawNonce.isEmpty {
                let message = fullNameOrError ?? "Falha na autenticação com a Apple."
                let lower = message.lowercased()
                let isCancel = lower.contains("cancel") || lower.contains("1001")
                DispatchQueue.main.async {
                    onResult(isCancel ? .cancelled : .failed, isCancel ? nil : message)
                }
                return
            }

            let credential = OAuthProvider.appleCredential(
                withIDToken: tokenString,
                rawNonce: rawNonce,
                fullName: nil
            )
            Auth.auth().signIn(with: credential) { authResult, error in
                if let error = error {
                    DispatchQueue.main.async {
                        onResult(.failed, error.localizedDescription)
                    }
                    return
                }

                // A Apple só envia o nome completo no primeiro login: sincroniza no perfil do Firebase Auth.
                if let user = authResult?.user,
                   let givenName = fullNameOrError,
                   !givenName.isEmpty,
                   (user.displayName ?? "").isEmpty {
                    let changeReq = user.createProfileChangeRequest()
                    changeReq.displayName = givenName
                    changeReq.commitChanges { _ in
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

#if canImport(GoogleSignIn)
        if let clientID = FirebaseApp.app()?.options.clientID,
           let rootVC = topViewController() {
            GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
            GIDSignIn.sharedInstance.signIn(withPresenting: rootVC) { signInResult, error in
                if let error = error {
                    let nsError = error as NSError
                    let isCancel = nsError.code == GIDSignInError.canceled.rawValue
                    DispatchQueue.main.async {
                        onResult(isCancel ? .cancelled : .failed, isCancel ? nil : error.localizedDescription)
                    }
                    return
                }

                guard let idToken = signInResult?.user.idToken?.tokenString,
                      let accessToken = signInResult?.user.accessToken.tokenString else {
                    DispatchQueue.main.async {
                        onResult(.failed, "Credencial do Google incompleta.")
                    }
                    return
                }

                let credential = GoogleAuthProvider.credential(
                    withIDToken: idToken,
                    accessToken: accessToken
                )
                Auth.auth().signIn(with: credential) { _, authError in
                    DispatchQueue.main.async {
                        if let authError = authError {
                            onResult(.failed, authError.localizedDescription)
                        } else {
                            onResult(.success, nil)
                        }
                    }
                }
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
                DispatchQueue.main.async {
                    onResult(isCancel ? .cancelled : .failed, isCancel ? nil : error.localizedDescription)
                }
                return
            }
            guard let credential = credential else {
                DispatchQueue.main.async {
                    onResult(.failed, "Não foi possível obter credenciais do Google.")
                }
                return
            }
            Auth.auth().signIn(with: credential) { _, authError in
                DispatchQueue.main.async {
                    if let authError = authError {
                        onResult(.failed, authError.localizedDescription)
                    } else {
                        onResult(.success, nil)
                    }
                }
            }
        }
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
