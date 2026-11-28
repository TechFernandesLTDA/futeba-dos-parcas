import XCTest
import FirebaseCore
import FirebaseAuth

/// #4671: sonda do login no modo bateria.
///
/// Reproduz exatamente o que o `BateriaEmulador` faz ao configurar o Firebase
/// (opções fictícias + emulador de Auth) e tenta o sign-in com a conta semeada,
/// imprimindo o erro real. Serve para separar "problema do app" de "problema do
/// ambiente" (keychain/entitlements do build de teste).
final class BateriaAuthProbeTests: XCTestCase {

    func testSignInContraEmulador() throws {
        let projeto = "demo-futebadosparcas"
        let host = "127.0.0.1"
        let portaAuth = 19099

        if FirebaseApp.app() == nil {
            let opcoes = FirebaseOptions(
                googleAppID: "1:000000000000:ios:0000000000000000",
                gcmSenderID: "000000000000"
            )
            opcoes.projectID = projeto
            opcoes.apiKey = "A" + String(repeating: "0", count: 38)
            opcoes.storageBucket = "\(projeto).appspot.com"
            FirebaseApp.configure(options: opcoes)
        }
        Auth.auth().useEmulator(withHost: host, port: portaAuth)

        // `DispatchSemaphore.wait` na main trava a fila onde o Firebase entrega o
        // callback (deadlock). `expectation` deixa o run loop rodar.
        let espera = expectation(description: "signIn")
        var resultado = "sem resposta"
        Auth.auth().signIn(
            withEmail: "jogador05@bateria.futeba.test",
            password: "Bateria#2026"
        ) { authResult, erro in
            if let erro = erro as NSError? {
                resultado = "ERRO domain=\(erro.domain) code=\(erro.code) :: \(erro.localizedDescription)"
            } else {
                resultado = "OK uid=\(authResult?.user.uid ?? "?")"
            }
            espera.fulfill()
        }
        wait(for: [espera], timeout: 30)

        print("=== BATERIA AUTH: \(resultado)")
        let anexo = XCTAttachment(string: resultado)
        anexo.name = "qa-bateria-auth"
        anexo.lifetime = .keepAlways
        add(anexo)
    }
}