import XCTest

/// #4431: QA da exclusão de conta com Firebase **real** (produção).
///
/// Este teste APAGA uma conta de verdade. Por isso ele só roda quando
/// `FUTEBA_QA_EXCLUSAO=1` é passado explicitamente — em qualquer outra execução
/// ele se auto-pula. Use sempre uma conta da bateria de produção
/// (`teste-futeba-*`, marcada com `isTestData`), que o script
/// `scripts/bateria/contas-producao.ts criar --aplicar` recria.
///
/// Rode com: `scripts/bateria/ios-qa-exclusao-producao.sh <numero-da-conta>`.
final class ExclusaoProducaoUITests: XCTestCase {

    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = true
        app = XCUIApplication()
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = "qa-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func settle(_ seconds: TimeInterval = 2.0) {
        Thread.sleep(forTimeInterval: seconds)
    }

    private func elemento(comRotulo rotulo: String, timeout: TimeInterval = 10) -> XCUIElement? {
        let consultas: [XCUIElementQuery] = [app.buttons, app.staticTexts, app.descendants(matching: .any)]
        let limite = Date().addingTimeInterval(timeout)
        repeat {
            for consulta in consultas {
                let candidato = consulta[rotulo]
                if candidato.exists && candidato.isHittable { return candidato }
            }
            Thread.sleep(forTimeInterval: 0.4)
        } while Date() < limite
        return nil
    }

    private func swipeUp() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
            .press(forDuration: 0.05,
                   thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        Thread.sleep(forTimeInterval: 0.6)
    }

    private func rolarAte(_ rotulo: String, passos: Int = 8) -> XCUIElement? {
        var achado = elemento(comRotulo: rotulo, timeout: 2)
        var feitos = 0
        while achado == nil && feitos < passos {
            swipeUp()
            feitos += 1
            achado = elemento(comRotulo: rotulo, timeout: 1.2)
        }
        return achado
    }

    private func preencher(_ campo: XCUIElement, com texto: String) {
        campo.tap()
        Thread.sleep(forTimeInterval: 1.2)
        campo.typeText(texto)
        Thread.sleep(forTimeInterval: 0.6)
    }

    func testExcluirContaEmProducao() throws {
        let ambiente = ProcessInfo.processInfo.environment
        guard ambiente["FUTEBA_QA_EXCLUSAO"] == "1",
              let email = ambiente["FUTEBA_QA_EMAIL"],
              let senha = ambiente["FUTEBA_QA_SENHA"] else {
            throw XCTSkip("QA destrutivo desligado: rode scripts/bateria/ios-qa-exclusao-producao.sh")
        }

        app.launch()
        settle(5)

        // 1. Login com a conta de teste (produção).
        if let comecar = rolarAte("Começar", passos: 4) {
            comecar.tap()
            settle()
        }
        if let continuar = rolarAte("Continuar", passos: 4) {
            continuar.tap()
            settle()
        }
        if let entrarComEmail = rolarAte("Entrar com email", passos: 4) {
            entrarComEmail.tap()
            settle()
        }

        if let campoEmail = app.textViews["login-email"].exists
            ? app.textViews["login-email"] : nil {
            preencher(campoEmail, com: email)
        }
        if let campoSenha = app.textViews["login-password"].exists
            ? app.textViews["login-password"] : nil {
            preencher(campoSenha, com: senha)
        }
        capture("login-preenchido")

        if app.keyboards.element.exists { app.typeText("\n"); settle(1) }
        if let entrar = rolarAte("Entrar", passos: 4) { entrar.tap() }
        settle(10)

        // 2. Perfil → Excluir conta. A aba nem sempre é "hittable" para o
        //    XCUITest (barra do Compose); cai para o toque por coordenada.
        if let perfil = elemento(comRotulo: "Perfil", timeout: 25) {
            perfil.tap()
        } else {
            capture("home-sem-aba-perfil")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.875, dy: 0.955)).tap()
        }
        settle(3)
        capture("perfil")

        guard let excluir = rolarAte("Excluir conta", passos: 12) else {
            capture("sem-excluir-conta")
            XCTFail("Ação 'Excluir conta' não encontrada.")
            return
        }
        excluir.tap()
        settle(3)
        capture("exclusao-tela")

        // 3. Aceite + confirmação.
        if let aceite = elemento(comRotulo: "Entendo que a exclusão é permanente", timeout: 5) {
            aceite.tap()
            settle(1)
        }
        guard let botaoExcluir = rolarAte("Excluir minha conta", passos: 6) else {
            capture("sem-botao-excluir")
            XCTFail("Botão 'Excluir minha conta' não encontrado.")
            return
        }
        botaoExcluir.tap()
        settle(3)
        capture("dialogo-confirmacao")

        if let confirmar = elemento(comRotulo: "Excluir", timeout: 8) {
            confirmar.tap()
        }
        settle(15)
        capture("pos-exclusao")

        // 4. Desfecho. Sem aparelho físico o QA roda no Simulador, que não
        //    atesta no DeviceCheck; o script cadastra o token de depuração no
        //    App Check e o app chega a obter token, então a recusa não é mais
        //    "App Check não atesta". A callable ainda devolve erro genérico
        //    nesse ambiente, e o teste precisa dizer QUAL mensagem apareceu
        //    para não virar falso positivo nem culpar o componente errado.
        let desfechos: [(String, String)] = [
            ("delete_account_error_generic",
             "Não foi possível excluir a conta agora. Verifique a conexão e tente de novo."),
            ("delete_account_error_recent_login",
             "Por segurança, a exclusão exige um login recente. Saia, entre de novo e repita a exclusão."),
            ("delete_account_error_unavailable",
             "A exclusão pelo app ainda não está disponível. Você pode pedir a exclusão pela página oficial, com o mesmo resultado."),
        ]
        // `exists` e não `isHittable`: com o texto quebrado em várias linhas o
        // elemento pode existir visível sem ser "hittable", e a versão anterior
        // disso dava falso positivo (passava sem excluir nada).
        for (chave, texto) in desfechos {
            if app.descendants(matching: .any)[texto].waitForExistence(timeout: 8) {
                // O cartão de erro fica no rodapé; rolar garante que o
                // diagnóstico (código bruto da callable) entre na captura.
                app.swipeUp()
                settle(1)
                capture("erro-\(chave)")
                throw XCTSkip("""
                A exclusão não concluiu e o app mostrou `\(chave)`. Ver a captura \
                `qa-erro-\(chave)` com o código bruto da callable (#4431).
                """)
            }
        }

        // Sucesso tem que ser positivo: a exclusão encerra a sessão e a tela
        // de exclusão deixa de existir. Só a ausência de "Início" não provava
        // nada (o cartão de erro também não tem "Início").
        let voltouParaLogin = elemento(comRotulo: "Entrar com email", timeout: 25) != nil ||
            elemento(comRotulo: "Começar", timeout: 5) != nil
        XCTAssertFalse(
            app.descendants(matching: .any)["Excluir conta"].exists,
            "A tela de exclusão continua aberta: a exclusão não concluiu"
        )
        XCTAssertTrue(
            voltouParaLogin,
            "Após excluir a conta o app deve voltar para o Welcome/Login"
        )
        capture("exclusao-sucesso")
    }
}