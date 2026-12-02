# REQUISITOS DE UX/UI: FUTEBA DOS PARÇAS — ANDROID + iOS (padrão 2026–2027)

Documento normativo de experiência do usuário, navegação, adaptabilidade, acessibilidade, privacidade e qualidade de plataforma para o **Futeba dos Parças** (`:app` Android, `:composeApp` / `iosApp/` iOS e referência de paridade com `web/`).

> **Níveis normativos:** **DEVE** = obrigatório (exigência de loja, plataforma ou acessibilidade). **DEVERIA** = padrão recomendado (só quebrar com justificativa escrita em `specs/DECISIONS.md`). **PODE** = opcional.
>
> Se um requisito deste documento entrar em conflito com uma especificação em `/specs/`, aponte o conflito e registre a decisão em `specs/DECISIONS.md` antes de implementar. Se a documentação oficial (Apple HIG, Material 3 Expressive, Android Developers) evoluir após esta revisão, siga a plataforma e atualize este documento.

---

## 0. CONTEXTO DO APP

- **Nome:** Futeba dos Parças
- **Objetivo em uma frase:** Organizar peladas amadoras, confirmação de presença, times, placar ao vivo, caixinha de grupos e gamificação (XP, níveis, ligas e medalhas) entre amigos.
- **Público e contexto de uso:** Jogadores e organizadores ("Donos do Jogo") de futebol amador (society, futsal, campo e areia). Uso frequente em movimento, com uma mão (zona do polegar), na beira da quadra/campo (ambiente externo com sol forte e barulho), além de gestão detalhada de grupos/jogos/caixinha em telas maiores (dobráveis, tablets e Web).
- **Tarefas principais (fluxos críticos):**
  1. Ver próximas peladas e confirmar/cancelar presença ou entrar na lista de espera (`Home` / `Jogos` → `Detalhe do Jogo`).
  2. Criar pelada, gerenciar lista de confirmados, sortear/montar times e acompanhar jogo ao vivo (`Criar Jogo` → `Detalhe do Jogo` → `Jogo ao Vivo` → `Votação MVP` / `Relatório Pós-Jogo`).
  3. Criar/participar de grupos, convidar parças via link e controlar caixinha (`Grupos` → `Detalhe do Grupo` → `Convidar` / `Caixinha`).
  4. Acompanhar XP, sequência (streak), divisões, medalhas e ranking da temporada (`Ranking` / `Perfil` → `Badges` / `Jornada de Nível`).
  5. Fazer check-in e descobrir quadras/jogos próximos (`Locais` / `Mapa de Locais` / deep link `/checkin/`).
- **Destinos de primeiro nível (máx. 5):**
  - **Android (`:app`):** 5 destinos — `Início` (`home`), `Jogos` (`games`), `Grupos` (`groups`), `Ranking` (`ranking`), `Perfil` (`profile`).
  - **iOS (`:composeApp`):** 4 destinos — `Início` (`home`), `Jogos` (`games`), `Grupos` (`groups`), `Perfil` (`profile`), com `Ranking`, `Badges` e `Locais` acessíveis a partir do hub da `HomeScreen` e por deep link.
- **Stack:**
  - **Android (`:app`):** Jetpack Compose + Material 3 Expressive (`compose-bom:2025.09.01`, `material3-adaptive-navigation-suite`), Koin, Navigation Compose, Kotlin `2.4.21`, `compileSdk 37`, `targetSdk 36`, `minSdk 24`.
  - **iOS (`:composeApp` + `iosApp/`):** Compose Multiplatform (`1.12.1`) com camada adaptativa `PlatformChrome` (`PlatformChromeKind.Cupertino`) + shell SwiftUI (`FutebaApp.swift` / `ContentView.swift`), iOS deployment target `15.0` (Xcode 26+ / SDK iOS 26+ em CI).
  - **Domínio compartilhado (`:shared`):** KMP (`commonMain`, `androidMain`, `iosMain`, `nativeAndAndroidMain`).
  - **Backend & Web (paridade):** Firebase (Auth, Firestore, Storage, Cloud Functions v2, FCM, App Check) + `web/` (React 18 + TypeScript + MUI 5).
- **Mercados e normas aplicáveis:**
  - **Brasil (mercado principal):** LGPD (Lei nº 13.709/2018) e ABNT NBR 17060 (acessibilidade em apps).
  - **União Europeia / Global (compatibilidade):** European Accessibility Act (EAA / EN 301 549), GDPR e WCAG 2.2 AA.
- **Conta, pagamentos, IA generativa e dados sensíveis:**
  - **Conta:** Sim (Firebase Auth — Google Sign-In + E-mail/Senha no Android; E-mail/Senha no iOS). Possui fluxo completo de exclusão de conta e dados in-app (`DeleteAccountScreen`, App Store 5.1.1(v)) e na Web (`futebadosparcas.com.br`), além de exportação de dados (`ExportMyDataViewModel`).
  - **Pagamentos:** Sim — assinatura "Sem anúncios" via Google Play Billing (`billing:9.1.0`) no Android e StoreKit 2 (`StoreService.swift`) no iOS (`RemoveAdsScreen`), além de registro informativo de caixinha/mensalidades/Pix do grupo (sem processamento financeiro direto dentro do app).
  - **IA generativa:** Não utiliza IA generativa atualmente (Seção 11 mantida como reserva normativa caso recursos de IA sejam introduzidos).
  - **Dados sensíveis / permissões:** Localização (`When In Use` para quadras/jogos próximos e check-in; sem `ACCESS_BACKGROUND_LOCATION`), câmera/fotos (via Photo Picker sem `READ_MEDIA_IMAGES`), microfone/áudio (mensagens de voz), notificações push (FCM) e biometria opcional.

---

## 1. Princípios

1. **Nativo primeiro.** Use componentes do sistema e das bibliotecas oficiais (`NavigationBar`, `NavigationRail`, `NavigationSuiteScaffold`, `ModalBottomSheet`, `TopAppBar`, `PickVisualMedia`, sheets e pickers nativos) antes de criar componentes próprios. Qualquer componente próprio (como `CupertinoTabItem` em `PlatformChrome.kt`) **DEVE** replicar semântica de acessibilidade, papéis, estados e animações nativas.
2. **Cada plataforma com sua convenção.** Material 3 Expressive no Android (`:app`) e HIG / Liquid Glass (`PlatformChromeKind.Cupertino`) no iOS (`:composeApp` + `iosApp/`). Mesma arquitetura de informação e regras de negócio (`:shared`), mas aparência e interação fiéis a cada plataforma — sem copiar UI de iOS no Android nem o contrário.
3. **Conteúdo em primeiro plano.** Barras e controles flutuam sobre o conteúdo ou cedem espaço com contraste adequado sem competir com listas de jogos, placar ao vivo ou formulários.
4. **Toda ação tem caminho visível.** Gesto é atalho, nunca o único caminho.
5. **Adaptativo por padrão.** Funciona em qualquer tamanho de janela, orientação e postura (retrato, paisagem, dobrável, tablet, janela livre e modo desktop).
6. **Acessível por padrão.** Conformidade mínima com **WCAG 2.2 AA**, atendendo à **ABNT NBR 17060** no Brasil e ao **EAA (EN 301 549)** na UE.

---

## 2. Arquitetura de informação e navegação

- **DEVE** manter navegação primária persistente com 3 a 5 destinos do mesmo nível:
  - Android (`:app`): 5 destinos na barra inferior / rail (`Início`, `Jogos`, `Grupos`, `Ranking`, `Perfil`).
  - iOS (`:composeApp`): 4 destinos na tab bar (`Início`, `Jogos`, `Grupos`, `Perfil`).
- **DEVE** exibir rótulo de texto claro e curto (uma palavra) junto ao ícone em cada destino. Ícone isolado sem rótulo **NÃO DEVE** ser usado na navegação primária.
- **NÃO** usar menu hambúrguer ou drawer como navegação principal no celular. Destinos secundários ficam acessíveis a partir dos hubs (`Home`, `Perfil`, `Ranking`, `Grupos`) ou em rail/sidebar em telas grandes.
- **Tab bar / Navigation bar é para navegar, não para ações.** Botões como `+ Criar Jogo` ou `+ Criar Grupo` ficam em `FAB` / `FAB menu` no Android e em botão de ação na toolbar ou conteúdo no iOS — nunca dentro da tab bar.
- **DEVE** manter a navegação primária visível nas telas de 1º nível (`showNavigation = currentDestination?.route in navRoutes`), ocultando-a em fluxos secundários/modais para evitar perda de espaço útil. No iOS, a tab bar **PODE** minimizar ao rolar para baixo e reexpandir ao rolar para cima.
- **NÃO** desabilitar nem ocultar abas quando não houver dados (ex.: sem jogos ou sem grupos). Mostre `EmptyState` explicando o motivo e oferecendo ação primária ("Criar pelada", "Descobrir grupos").
- **DEVE** preservar o estado de cada aba (`saveState = true` / `restoreState = true` com `launchSingleTop = true` e `popUpTo` para o destino inicial do shell autenticado). Tocar na aba ativa **DEVERIA** retornar à raiz da aba ou ao topo da lista.
- **Badges** só para o que exige atenção real (notificações não lidas, pendências de aprovação ou fila de revisão admin).
- **Busca:** no Android, barra de busca integrada ao topo da tela de lista (`Jogos`, `Grupos`, `Jogadores`, `Locais`); no iOS, barra de busca ou aba dedicada se o volume exigir.
- **Android:** **NÃO** juntar `NavigationBar` e floating toolbar na mesma tela. Use `NavigationBar` / `NavigationRail` nas telas primárias e `TopAppBar` / ações contextuais nas telas internas.
- **Tela grande (`width >= 600dp` no Android, size class regular no iOS):**
  - Android: `AdaptiveNavigationScaffold` (`NavigationSuiteScaffold`) alterna automaticamente de `NavigationBar` (`< 600dp`) para `NavigationRail` (`>= 600dp`), com suporte a `resolveAdaptiveNavigationSuiteType(widthDp)`.
  - iOS / CMP: layouts responsivos com `BoxWithConstraints` (`expandedLayout`) e `AdaptiveNavigationRail` (rail lateral em `PlatformChrome.kt`) para telas grandes (`>= 600dp`), alternando da tab bar inferior para rail lateral sem drawer primário.
- **iPhone Duo e telas largas e baixas:** seguir o posicionamento vertical do sistema para tab bar e toolbar; não forçar barra horizontal em viewport compacto em altura.
- **Deep links (`App Links` e `Universal Links`):**
  - **DEVE** abrir a tela certa com pilha de voltar coerente (`Home` como pai lógico, nunca fechando o app no primeiro voltar quando aberto externamente).
  - Contrato real vigente por camada:
    - **Android (`AndroidManifest.xml` App Links):** `https://futebadosparcas.com.br` e `https://futebadosparcas.web.app` nos prefixos `/join/`, `/invite/`, `/checkin/`, `/game/`.
    - **KMP / iOS (`shared/.../DeepLinkRoute.kt` & `AppRoutes.resolveDeepLink`):** esquema customizado `futeba://` e hosts `futebadosparcas.com.br`, `www.futebadosparcas.com.br`, `futeba.app`, `www.futeba.app`, `futebadosparcas.page.link` para `/game/{id}`, `/game/{id}/join`, `/game/{id}/live`, `/group/{id}`, `/group/{id}/join`, `/invite/{code}`, `/ranking`, `/profile`, `/profile/{userId}`, `/location/{locationId}` (sujeito a expansão coordenada caso novas rotas sejam declaradas no manifesto).
- **Profundidade:** tarefas principais (confirmar presença, montar times, votar MVP, lançar na caixinha) com no máximo 3 níveis a partir da raiz.

---

## 3. Voltar, fechar e modais

- **iOS:** manter o botão voltar no canto superior esquerdo e o gesto nativo de swipe a partir da borda esquerda. Nunca bloquear o swipe de borda.
- **Android:** **DEVE** suportar voltar preditivo (`android:enableOnBackInvokedCallback="true"` no `AndroidManifest.xml`, `BackHandler` / `PredictiveBackHandler` apenas quando há estado pendente real). **NÃO** interceptar o voltar na raiz (`MainActivityCompose` corrigido na #4149) nem criar botão voltar próprio no lugar do sistema.
- **Proteção contra perda de dados:** antes de descartar dado digitado em criação/edição (`CreateGameScreen`, `CreateGroupScreen`, `EditProfileScreen`, `CashboxScreen`, `ReportDialog`), **DEVE** confirmar o descarte ou preservar rascunho. Voltar, girar a tela ou ir para segundo plano nunca pode perder dados preenchidos.
- **Modais e Bottom Sheets:**
  - Usar apenas para tarefa curta e autocontida (filtros, seleção de posição, confirmação, `WhatsNewBottomSheet`, denúncia/bloqueio).
  - **DEVE** ter alça de arrasto quando arrastável (`BottomSheetDefaults.DragHandle()` / `CupertinoSheetGrabber()`), botão Fechar/Cancelar visível, fechamento ao tocar fora quando não houver dado em risco e suporte a alturas média/grande. Em paisagem ou tela grande, considerar side sheet ou dialog central com largura máxima controlada.
- **Alertas:** apenas para decisão crítica ou destrutiva (excluir conta, remover jogador, sair do grupo, encerrar jogo). Botão destrutivo com cor `error` e verbo explícito no rótulo ("Excluir conta", "Remover", "Sair") — nunca "OK" genérico.
- **Evitar modal sobre modal** (ex.: não abrir diálogo de erro por cima de bottom sheet já aberto sem dispensar ou embutir o feedback no próprio sheet).

---

## 4. Ações, menus e comandos

- **Uma ação primária dominante por tela:**
  - Android: `FloatingActionButton` / `ExtendedFloatingActionButton` (ou FAB menu com 2 a 6 ações relacionadas, respeitando `AppDimensions.fab_clearance = 88.dp` nas listas).
  - iOS: botão proeminente na barra superior ou CTA primário no conteúdo.
- **Ações secundárias:** em menu de overflow (`DropdownMenu` com ícone `MoreVert` no Android; menu do sistema / reticências reservadas a overflow no iOS).
- **Menu contextual (toque e segure)** sobre itens de lista (jogadores, mensagens, transações da caixinha) **DEVE** ter caminho visível equivalente (botão `...` no card ou ações na tela de detalhe).
- **Rótulos claros:** verbo + objeto ("Confirmar presença", "Criar pelada", "Exportar meus dados", "Excluir conta").
- **Ação destrutiva:** preferir **Desfazer** via `Snackbar` (mínimo 5 s, pausável para acessibilidade) quando reversível; exclusões permanentes (excluir conta, excluir grupo, remover transação confirmada) **DEVEM** exigir confirmação explícita.
- **Evitar botão desabilitado sem explicação:** preferir manter habilitado com validação e feedback claro do campo/regra faltante ao tocar, ou explicar inline o pré-requisito (ex.: horário mínimo, saldo, verificação pendente).

---

## 5. Gestos (tocar, arrastar, deslizar, pinçar)

- **Só gestos padrão com significado padrão:** tocar = ativar; tocar e segurar = opções; arrastar = mover/rolar; deslizar = rolar, navegar em abas ou ação rápida no item; pinçar = zoom (quadro tático / mapa); deslizar da borda = voltar/sistema.
- **NUNCA conflitar com gestos do sistema:** manter áreas seguras livres de alvos de arrasto nas bordas laterais (voltar), borda inferior (início) e topo (notificações/Dynamic Island).
- **Swipe em item de lista:** quando usado, **DEVE** ter alternativa visível (botão/menu no item), direção consistente em todo o app (ex.: esquerda = ação destrutiva/remover), rótulo + cor ao revelar, e permitir **Desfazer** quando completar ação destrutiva. **NÃO** usar swipe horizontal em item dentro de telas com `HorizontalPager` / carrossel horizontal.
- **Arrastar e soltar** (ex.: `TacticalBoardScreen`, ajuste de times ou sliders): **DEVE** oferecer alternativa de toque simples sem arrasto (**WCAG 2.5.7**), como seleção por toque ("Mover para Time A/B", botões `+`/`-`, toque na trilha).
- **Gestos multi-dedo ou de trajetória** (pinçar no mapa/quadro tático): **DEVE** haver botões de zoom/ajuste equivalentes (**WCAG 2.5.1**).
- **Disparo ao soltar:** ações de botão/arrasto disparam no release, permitindo cancelar arrastando para fora.
- **Puxar para atualizar (`PullToRefreshBox`):** apenas em listas com dados dinâmicos (jogos, grupos, ranking, notificações, caixinha), sempre com indicador visível.
- **Pista visual e háptica:** gestos não óbvios precisam de pista visual (alça, dica discreta). Háptico leve (`HapticManager` / `VibrationHelper`) em confirmações, check-in e desbloqueio de conquista, respeitando preferências do sistema.
- **Sensores:** nenhuma função pode depender de chacoalhar ou inclinar o aparelho sem botão alternativo.

---

## 6. Layout, toque e ergonomia

- **Alvos de toque mínimos:**
  - Android: **48x48 dp** ou mais (`AppDimensions.height_button_large = 48.dp`, `AppDimensions.height_tab_row = 48.dp`, `heightIn(min = 48.dp)` / `minimumInteractiveComponentSize()`).
  - iOS: **44x44 pt** ou mais (no CMP compartilhado usamos `48.dp` para atender com folga Android e iOS).
  - Espaçamento mínimo de **8 dp/pt** (`AppDimensions.spacing_small`) entre alvos adjacentes. Nunca abaixo de 24x24 (**WCAG 2.5.8**).
- **Zona do polegar:** ações mais frequentes (confirmar presença, abrir próximo jogo, placar rápido) posicionadas na metade inferior ou facilmente alcançáveis com uma mão; ações destrutivas (excluir conta, cancelar pelada, expulsar membro) afastadas das ações frequentes.
- **Edge-to-edge e áreas seguras:**
  - Android: `enableEdgeToEdge()` ativo em `MainActivityCompose` (obrigatório em API 36+), desenhando atrás das barras do sistema e aplicando `WindowInsets` (status, barra de navegação, teclado `imePadding`, recorte de câmera).
  - iOS: respeito a `safeDrawing` / `safeArea` e Dynamic Island/notch.
- **Layout adaptativo:**
  - `WindowSizeClass` / `BoxWithConstraints`, sem larguras fixas rígidas, textos corridos limitados (45–75 caracteres por linha / `contentMaxWidth` em telas largas) e rolagem garantida em todas as telas.
- **Retrato, paisagem, dobráveis e multi-janela:**
  - `AndroidManifest.xml` mantém `android:resizeableActivity="true"` e **NÃO** trava `android:screenOrientation="portrait"` em `MainActivityCompose` (Android 16+ ignora travas de orientação em telas `>= 600dp` e Android 17 remove o opt-out).
  - Preservar estado de UI (`rememberSaveable`, `ViewModel` / `StateFlow`) em rotação, dobra, redimensionamento e multi-janela.
  - Em dobráveis, usar grades com número par de colunas e evitar posicionar controles principais sobre a dobra.
- **Temas claro, escuro e alto contraste:**
  - Temas `LIGHT`, `DARK` e `SYSTEM` completos + modo de alto contraste (`HighContrastTheme.kt` / `ContrastLevel.HIGH`), consumindo tokens semânticos (`MaterialTheme.colorScheme.*`, `shared/design-tokens.json`) — nunca hex hardcoded em `sx`/`Modifier`.
  - **iOS:** efeito translúcido estilo Liquid Glass (`CupertinoChromeAlpha` em `PlatformChrome.kt`) **apenas** em barras e controles de navegação/sheets, nunca sobre o conteúdo principal; legibilidade preservada com `rememberReduceTransparency()` e `rememberIncreaseContrast()` (`VisualAccessibility.kt` / `resolveCupertinoSurfaceAlpha`).
  - **Android:** cor dinâmica (`dynamicLightColorScheme` / `dynamicDarkColorScheme` em API 31+) opcional via preferência do usuário, mantendo contraste e usando forma/cor/tipografia M3 Expressive (`ExpressiveShapeTokens`, `FutebaTypography`).
- **Hierarquia visual:** um título principal por tela (`semantics { heading() }`), peso/escala de `FutebaTypography` indicando prioridade e CTA principal destacado por cor e forma.

---

## 7. Acessibilidade (mínimo WCAG 2.2 AA)

- **Contraste:** texto normal `>= 4,5:1` (ex.: verde primário canônico `#00852A` sobre `#FFFFFF` = `4,76:1`); texto grande, ícones e componentes funcionais `>= 3:1` nos temas claro, escuro e alto contraste (`ContrastHelper`).
- **Cor nunca é o único indicador:** status de jogo (confirmado, lotado, cancelado, em andamento), saldo da caixinha e ranking combinam cor + ícone + rótulo textual.
- **Rótulos acessíveis:** todo elemento interativo possui `contentDescription` ou texto visível equivalente (compatível com **Voice Access** e **Voice Control**). Ícones puramente decorativos ou acompanhados de `label` visível usam `contentDescription = null` para evitar anúncio duplicado no TalkBack/VoiceOver.
- **Papéis, estados e valores:** expor `Role.Tab`, `Role.Button`, `Role.Checkbox`, `stateDescription` (selecionado/não selecionado, confirmado/pendente) e valores de controles.
- **Ordem de leitura e agrupamento:** ordem lógica equivalente à visual; cards compostos agrupam filhos relevantes (`mergeDescendants`) para leitura coesa.
- **Escala tipográfica:** Dynamic Type (iOS) e `fontScale` (Android) até **200% ou mais** sem truncar labels críticos nem sobrepor botões/cards (evitar alturas fixas em containers de texto; usar `heightIn(min = ...)`).
- **Reduzir Movimento:** `LocalReducedMotion` (`AppMotion.kt` / `Motion.kt`) lê `ANIMATOR_DURATION_SCALE` e troca slides com spring por `fade` simples ou `EnterTransition.None` / `ExitTransition.None` (duracão `0 ms` para tokens reduzidos).
- **Teclado externo e Switch Control / Switch Access:** navegação completa por Tab/setas, foco visível, sem armadilha de foco em modais e suporte a atalhos globais em `MainActivityCompose` (`H` Início, `G` Jogos, `P` Grupos, `R` Ranking, `U` Perfil).
- **Mudanças de estado anunciadas:** snackbars, erros de formulário, carregamento e eventos em tempo real usam `LiveRegionMode.Polite`/`Assertive` quando apropriado e duração acessível.
- **Limites de tempo e mídia:** sem conteúdos piscando > 3 vezes/s; vídeos de clipes de jogo (`Media3`) com controles acessíveis e suporte a legenda quando aplicável.
- **Login sem barreira cognitiva:** permitir colar senha/código OTP, autofill, gerenciador de senhas (Credential Manager no Android, Keychain/AutoFill no iOS) e biometria opcional.
- **App Store:** preencher as **Accessibility Nutrition Labels** no App Store Connect refletindo estritamente o que foi verificado em aparelho real.

---

## 8. Formulários e entrada

- **Rótulo visível e persistente:** usar `OutlinedTextField` com `label` persistente. Placeholder nunca substitui rótulo.
- **Teclado e `KeyboardType` / `ContentType` adequados:** e-mail, telefone, CPF (numérico), senha, busca, valor monetário (`CashboxScreen`), data/hora.
- **Validação amigável:** validar ao sair do campo (`onFocusChanged`) ou ao enviar — evitar mensagens de erro piscando a cada tecla. Exibir texto de erro abaixo do campo, anunciado ao leitor de tela, com instrução objetiva de correção.
- **Sem redundância (WCAG 3.3.7):** não solicitar novamente dados já conhecidos do perfil (nome, e-mail, telefone, posição preferida).
- **Fluxos longos:** criar jogo ou onboarding em seções claras com estado preservado em caso de interrupção.
- **Visibilidade com teclado aberto:** `android:windowSoftInputMode="adjustResize"` + `imePadding()` / rolagem garantindo que campo focado e botão de envio fiquem visíveis acima do teclado virtual.
- **Seletores do sistema:** usar date/time pickers nativos e Photo Picker (`PickVisualMedia` no Android, `PHPicker` no iOS) em vez de entradas manuais frágeis ou permissões amplas.

---

## 9. Feedback, estados e conteúdo

- **Responsividade imediata:** toda interação responde visual ou hapticamente em `< 100 ms`. Cargas > 1 s exibem `ShimmerLoading` / `LoadingState` / indicador de progresso; abertura > 2 s exibe feedback de splash/carregamento.
- **Estados obrigatórios em toda tela:**
  - `Loading` (`ShimmerLoading` / `LoadingState` / `Skeleton`)
  - `Empty` (`EmptyState` com ícone da categoria, explicação clara e ação sugerida)
  - `Error` (`ErrorState` com causa amigável, sem stacktrace/código cru, e botão `Tentar novamente`)
  - `Offline` (dados em cache Room/Firestore local + aviso discreto de modo offline + fila/sincronização quando suportado)
  - `NoPermission` (explicação do porquê da permissão e atalho para conceder ou continuar em fluxo alternativo sem bloquear o app)
  - `Success` (renderização normal + confirmação clara após mutação)
- **Texto e tom:** PT-BR natural, voz ativa, termos do domínio ("Pelada", "Parça", "Caixinha", "Dono do Jogo") sem jargão técnico e sem culpar o usuário.
- **Onboarding enxuto:** até 3 passos (`WelcomeScreen` → `PermissionOnboardingScreen` → `LoginScreen`) com opção de pular permissões opcionais; explicar recursos no contexto de uso.
- **Notificações:** apenas eventos relevantes (convocação, confirmação, lembrete de pelada, votação MVP, atualização de grupo), com canal dedicado (`futeba_notifications`), agrupamento e deep link direto para o contexto — nunca spam promocional.

---

## 10. Permissões, privacidade e conta

- **Permissão no contexto:** solicitar localização, câmera ou microfone apenas quando o usuário aciona a funcionalidade que depende dela, explicando o benefício antes do prompt do sistema. O app **DEVE** continuar utilizável em modo reduzido caso negada (ex.: escolher local manualmente sem GPS).
- **Pickers sem permissão ampla:** uso do Photo Picker do sistema (`READ_MEDIA_IMAGES` e `READ_EXTERNAL_STORAGE` removidos do `AndroidManifest.xml`). Para Android 17+, adotar pickers por sessão onde aplicável.
- **Minimização e conformidade legal (LGPD / GDPR):** coletar apenas o necessário; política de privacidade acessível dentro do app (`AboutScreen` / `ProfileScreen`), consentimento UMP/ATT antes de anúncios personalizados (`AdsController` / `AdsService.swift`) e `PrivacyInfo.xcprivacy` no iOS.
- **Exclusão e portabilidade de conta (App Store 5.1.1(v) e Google Play):**
  - **DEVE** existir exclusão de conta e dados dentro do app (`DeleteAccountScreen` em `:app` e `:composeApp`) e via link web (`https://futebadosparcas.com.br`).
  - Exportação dos dados do usuário disponível via `ExportMyDataViewModel`.
  - Se Sign in with Apple vier a ser habilitado no iOS, **DEVE** revogar os tokens da Apple no servidor durante a exclusão de conta.
- **Segurança (OWASP MASVS):** tokens e segredos protegidos em Keystore / Keychain (`EncryptedSharedPreferences` / `PushTokenSecureStore.swift`), `usesCleartextTraffic="false"` e `NSAllowsArbitraryLoads=false` (TLS obrigatório), Firebase App Check (`PlayIntegrity` / `AppAttest`), zero segredos hardcoded no binário e zero PII em logs.

---

## 11. IA generativa (não aplicável atualmente — reserva normativa)

O **Futeba dos Parças** **não** utiliza IA generativa em produção hoje. Caso recursos com IA generativa sejam propostos no futuro (necessitando spec SDD prévia em `/specs/`):
- **DEVE** sinalizar claramente o conteúdo gerado por IA, permitir editar/desfazer/descartar, exigir confirmação antes de qualquer ação irreversível e informar limitações/privacidade dos dados enviados.
- **PODE** expor atalhos seguros do app a agentes do sistema via `AppFunctions` (Android 17) e `App Intents` (iOS) quando houver caso de uso validado.

---

## 12. Performance e estabilidade

- **Cold start:** conteúdo útil visível em `< 2 s` (Baseline Profile `:baselineprofile` + `ProfileInstaller`, sem I/O bloqueante na thread principal).
- **Fluidez:** `>= 60 fps` (orçamento `<= 16 ms`/frame) e suporte a `120 Hz` (`CADisableMinimumFrameDurationOnPhone=true` no `Info.plist`). Nunca bloquear a UI thread.
- **Android Vitals:** manter crash percebido `< 1,09%` e ANR percebido `< 0,47%` na média (`< 8%` por modelo).
- **Memória e imagens:** cache e redimensionamento de imagens via Coil 3; atenção aos limites estritos de memória em background/foreground no Android 17.
- **Rede lenta/instável:** timeouts, retentativa com backoff e uso de cache local (Room + cache Firestore) sem travar a interface.

---

## 13. Plataforma e loja (vigente em dez/2026)

- **Android:** `targetSdk = 36` (exigido pelo Google Play desde 31/08/2026) e `compileSdk = 37` já configurado em `app/build.gradle.kts`; planejar bump de `targetSdk = 37` (Android 17) para o ciclo de 2027. UI 100% Jetpack Compose.
- **iOS:** build em CI com Xcode 26+ e SDK iOS 26+ (exigido pela App Store desde 28/04/2026), com validação contínua para iOS 27 (Liquid Glass + controles de transparência/contraste).
- **KMP / CMP (`:composeApp`):** validar continuamente a entrega nativa de edge-to-edge, voltar preditivo (Android), swipe de borda (iOS), cromática Cupertino/Liquid Glass (`PlatformChrome.kt`) e escala dinâmica de fonte (`FontScale.kt`).

---

## 14. Entregáveis do Projeto

### 14.1 Mapa de navegação (Android, iOS/CMP e Deep Links)

#### Android (`:app` — `MainActivityCompose` / `AppNavGraph.kt`)
- **Destinos de 1º nível (5 — `AdaptiveNavigationScaffold`):**
  1. `Screen.Home` (`home`) — `HomeScreen`
  2. `Screen.Games` (`games`) — `GamesScreen`
  3. `Screen.Groups` (`groups`) — `GroupsScreen`
  4. `Screen.Ranking` (`ranking`) — `RankingScreen`
  5. `Screen.Profile` (`profile`) — `ProfileScreen`
- **Telas internas principais (2º/3º nível, sem barra inferior):**
  - **Fluxo de Jogo:** `CreateGame` (`create_game`), `GameDetail` (`game_detail/{gameId}`), `LiveGame` (`live_game/{gameId}`), `MVPVote` (`mvp_vote/{gameId}`), `TacticalBoard` (`tactical_board`), `BlockedPlayers` (`game/{gameId}/blocked_players`), `PublicGames` (`public_games`), `Schedules` (`schedules`).
  - **Fluxo de Grupos & Social:** `CreateGroup` (`create_group`), `GroupDetail` (`group_detail/{groupId}`), `InvitePlayers` (`invite_players/{groupId}`), `Cashbox` (`cashbox/{groupId}`), `GroupWall` (`group_wall/{groupId}`), `DiscoverGroups` (`groups/discover`), `SocialFeed` (`social_feed`), `Players` (`players`), `NearbyPlayers` (`nearby_players`), `DirectMessages` (`direct_messages`), `DirectConversation` (`direct_conversation/{chatId}`).
  - **Gamificação & Locais:** `League` (`league`), `Statistics` (`statistics`), `Evolution` (`evolution`), `Badges` (`badges`), `LevelJourney` (`level_journey`), `WeeklyRanking` (`weekly_ranking`), `LocationsMap` (`locations_map`), `LocationDetail` (`location_detail`), `ManageLocations` (`manage_locations`), `FieldOwnerDashboard` (`field_owner_dashboard`).
  - **Perfil, Conta & Sistema:** `EditProfile` (`edit_profile`), `Preferences` (`preferences`), `ThemeSettings` (`theme_settings`), `GamificationSettings` (`gamification_settings`), `ConnectedAccounts` (`connected_accounts`), `RemoveAds` (`remove_ads`), `Notifications` (`notifications`), `About` (`about`), `WhatsNew` (`whats_new`), `UserManagement` (`user_management`), `AdminGameReviewQueue` (`admin_game_review_queue`).
- **Gates/Modais pré-main e overlays:** `SplashActivityCompose`, `LoginActivityCompose`, `RegisterActivityCompose`, `AntiBotGate` (`PhoneVerificationScreen` → `CpfVerificationScreen`), `OnboardingFlow`, `PostGameDialog`, `WhatsNewBottomSheet`.

#### iOS (`:composeApp` — `App.kt` / `AppRoutes.kt` + `iosApp/FutebaApp.swift`)
- **Shell nativo SwiftUI:** `FutebaApp.swift` → `ContentView.swift` (`ComposeView` / `MainViewControllerKt`) com suporte a `.onOpenURL` e pontes nativas (`AdsService`, `StoreService`, `LocationService`, `PushTokenManager`).
- **Destinos de 1º nível (4 — `AdaptiveTabBar` com `PlatformChromeKind.Cupertino`):**
  1. `AppRoutes.HOME` (`home`)
  2. `AppRoutes.GAMES` (`games`)
  3. `AppRoutes.GROUPS` (`groups`)
  4. `AppRoutes.PROFILE` (`profile`)
- **Fluxo de autenticação/onboarding:** `WELCOME` → `PERMISSION_ONBOARDING` → `LOGIN` (`REGISTER`) → `PROFILE_SETUP` → `HOME` (limpando a pilha de autenticação via `navigateToHomeClearingBackStack()`).
- **Telas internas principais:** `CREATE_GAME`, `GAME_DETAIL` (`game/{gameId}`), `GROUP_DETAIL` (`group/{groupId}`), `POST_GAME_REPORT` (`post_game_report/{gameId}`), `OWNER_STATS` (`owner_stats/{ownerId}`), `TEAM_FORMATION` (`team_formation/{gameId}`), `MVP_VOTING` (`mvp_voting/{gameId}`), `INVITE_PLAYERS` (`invite_players/{groupId}`), `JOIN_BY_INVITE` (`join_invite/{inviteCode}`), `BLOCKED_PLAYERS`, `RANKING`, `BADGES`, `LOCATIONS`, `CASHBOX`, `THEME_SETTINGS`, `WHATS_NEW`, `REMOVE_ADS`, `DELETE_ACCOUNT`, `ADMIN_GAME_REVIEW`.

#### Deep Links (`DeepLinkHelper.kt`, `AndroidManifest.xml`, `iosApp.entitlements`, `DeepLinkRoute.kt`, `AppRoutes.resolveDeepLink`)
- **Android (`AndroidManifest.xml` + `DeepLinkHelper.kt`):**
  - App Links verificados (`android:autoVerify="true"`): `https://futebadosparcas.com.br` e `https://futebadosparcas.web.app` nos prefixos `/join/`, `/invite/`, `/checkin/`, `/game/`.
- **iOS / KMP (`iosApp.entitlements` + `DeepLinkRoute.kt` + `AppRoutes.resolveDeepLink`):**
  - Domínios/Universal Links (`iosApp.entitlements`): `applinks:futebadosparcas.com.br`, `applinks:www.futebadosparcas.com.br`, `applinks:futeba.app`, `applinks:futebadosparcas.web.app` (com validação em `DeepLinkRoute.supportedHosts`: `futeba.app`, `www.futeba.app`, `futebadosparcas.com.br`, `www.futebadosparcas.com.br`, `futebadosparcas.page.link`) + esquema customizado `futeba://`.
  - Rotas resolvidas no `AppRoutes.resolveDeepLink`: `/game/{id}`, `/game/{id}/join`, `/game/{id}/live` → `GAME_DETAIL`; `/invite/{code}` → `JOIN_BY_INVITE`; `/group/{id}`, `/group/{id}/join` → `GROUP_DETAIL`; `/ranking`, `/group/{id}/ranking` → `RANKING`; `/profile`, `/profile/{userId}` → `PROFILE`; `/location/{locationId}` → `LOCATIONS`.

### 14.2 Catálogo resumido das telas principais

| Tela | Objetivo | Ação primária | Componentes nativos Android / iOS (CMP) | Estados obrigatórios | Gestos + alternativa de toque |
| --- | --- | --- | --- | --- | --- |
| **Início (`HomeScreen`)** | Resumo da agenda, próximo jogo, XP/streak e atalhos | Confirmar/abrir próximo jogo | Android: `NavigationBar`/`NavigationRail`, `TopAppBar`, `Card`, `PullToRefreshBox`; iOS: `AdaptiveTopBar`, `AdaptiveTabBar` (Cupertino) | Loading (shimmer), Empty (convite para criar/buscar pelada), Error + retry, Offline (cache), Success | Pull-to-refresh + botão atualizar/trocar aba; rolagem vertical |
| **Jogos (`GamesScreen`)** | Listar e filtrar peladas abertas, confirmadas e passadas | Abrir detalhe ou criar novo jogo (`FAB` / botão toolbar) | Android: `FilterChip`, `LazyColumn`, `FloatingActionButton`, `PullToRefreshBox`; iOS: `AdaptiveTopBar`, `AdaptiveTabBar`, `FilterChip` + botão criar | Loading, Empty (criar/descobrir peladas), Error + retry, Offline, Success | Scroll + pull-to-refresh; swipe nunca obrigatório (ações por clique no card) |
| **Detalhe do Jogo (`GameDetailScreen`)** | Gerenciar presenças, lista de espera, times e check-in | Confirmar presença / iniciar jogo | `TopAppBar` / `AdaptiveTopBar`, `ModalBottomSheet` / `AdaptiveModalBottomSheet`, `AlertDialog` para confirmações | Loading, Empty (sem confirmados), Error + retry, Offline, Success | Toque simples para confirmar/sair/alternar posição; menu overflow para ações secundárias do organizador |
| **Jogo ao Vivo (`LiveGameScreen`)** | Registrar gols, assistências, defesas, cronômetro e placar | Registrar evento da partida | Botões grandes `>= 48dp` na zona inferior, placar com `LiveRegion`, confirmação/desfazer | Loading, Empty (sem eventos ainda), Error + retry, Offline (buffer/retry), Success | Todos os controles por toque direto (nenhum gesto escondido) |
| **Grupos & Caixinha (`GroupsScreen`, `GroupDetailScreen`, `CashboxScreen`)** | Organizar turmas recorrentes, convites e finanças do grupo | Criar grupo / convidar / lançar na caixinha | `NavigationBar` / `AdaptiveTabBar`, `OutlinedTextField`, `ModalBottomSheet`, `Snackbar` | Loading, Empty, Error + retry, Offline, Success | Exclusões via menu/botão visível + confirmação ou desfazer |
| **Ranking & Jornada (`RankingScreen`, `BadgesScreen`, `LevelJourneyScreen`)** | Exibir classificação da temporada, XP e medalhas | Filtrar temporada/categoria ou inspecionar conquista | `TabRow` / `FilterChip`, cards de pódio com contraste AA e ícones não dependentes só de cor | Loading, Empty, Error + retry, Offline, Success | Alternância de filtros por toque nos chips |
| **Perfil & Conta (`ProfileScreen`, `ThemeSettingsScreen`, `DeleteAccountScreen`, `RemoveAdsScreen`)** | Gerir dados, tema, acessibilidade, assinatura e exclusão de conta | Editar perfil / gerenciar tema / excluir conta | `AdaptiveTopBar`, `RadioButton`/`Switch`, `AlertDialog` com ação destrutiva explícita, StoreKit 2 / Play Billing | Loading, Error + retry, Offline (aviso para ações de conta/compra), Success | Toda configuração acionável por toque e navegação de teclado |
| **Quadro Tático & Mapa (`TacticalBoardScreen`, `LocationsMapScreen`)** | Posicionar jogadores em campo e localizar quadras | Posicionar jogador / selecionar quadra | Canvas tático / Google Maps Compose com controles explícitos | Loading, Empty, Error, Sem permissão de localização (fallback lista/busca), Success | Pinçar/arrastar sempre acompanhados de botões +/- e seleção por toque (WCAG 2.5.1 / 2.5.7) |

### 14.3 Tokens de design mapeados (M3 Expressive & Apple HIG / Liquid Glass)

- **Fonte única:** `shared/design-tokens.json` e `DESIGN_TOKENS.md`, espelhados em `app/.../ui/theme/` (`Color.kt`, `Typography.kt`, `Shape.kt`, `AppDimensions.kt`, `AppMotion.kt`, `HighContrastTheme.kt`) e `composeApp/.../ui/theme/` + `ui/adaptive/PlatformChrome.kt`.
- **Cores (Claro / Escuro / Alto Contraste):**
  - Marca primária: `#00852A` (Light — contraste `4,76:1` sobre `#FFFFFF`), `#4ADE80` (Dark); Secundária `#005FCC` / `#5CC8FF`; Erro `#D32F2F` / `#FFB4AB`.
  - Superfícies neutras em escala tonal (`containerLowest` → `containerHighest`) e suporte a `ContrastLevel.HIGH` (`HighContrastTheme.kt`) + Dynamic Color opcional no Android.
  - Gamificação (`Gold #FFD700`, `Silver #E0E0E0`, `Bronze #CD7F32` / `#E8924A` dark, `Diamond #B9F2FF`) sempre acompanhada de cálculo de contraste (`ContrastHelper`).
- **Tipografia escalável:** família `Poppins` (`FutebaTypography`) seguindo a escala M3 (`displayLarge` 57sp → `labelSmall` 11sp), escalonada automaticamente por `fontScale` / Dynamic Type (`FontScale.kt` no CMP).
- **Espaçamento e alvos:** grade base de `8 dp` (`xs=4`, `sm=8`, `md=16`, `lg=24`, `xl=32`, `xxl=48` em `AppDimensions`), com alvos interativos mínimos de `48.dp` (`height_button_large`, `height_tab_row`, `heightIn(min = 48.dp)`), folga de FAB `fab_clearance = 88.dp` e `spacing_small = 8.dp` entre alvos.
- **Formas e cromática de plataforma:** `FutebaShapes` (`extraSmall=4dp`, `small=8dp`, `medium=12dp`, `large=16dp`, `extraLarge=28dp`) + `ExpressiveShapeTokens` (`RoundedPolygon` / `MedalContainer` no Android) e superfícies translúcidas `CupertinoChromeAlpha` (`TopBar=0.86f`, `TabBar=0.88f`, `Sheet=0.94f`) + `CupertinoSheetGrabber` no iOS (`PlatformChrome.kt`).
- **Motion e acessibilidade:** `MotionDuration` (`Short=150ms`, `Medium=300ms`, `Long=500ms`, todos `0ms` em modo reduzido) e `MotionEasing` (`Standard`, `Decelerate`, `Accelerate`) com `LocalReducedMotion`.

### 14.4 Testes de contrato e acessibilidade no repositório

- `app/src/test/java/com/futebadosparcas/ui/UxRequirements2026ContractTest.kt` — contrato automatizado validando `REQUISITOS_UX.md`, flags de manifesto (`enableOnBackInvokedCallback`, `resizeableActivity`, `autoVerify`, ausência de trava `portrait`), constantes de alvo de toque `>= 48.dp` em `AppDimensions` e breakpoints adaptativos (`< 600dp` vs `>= 600dp`).
- `app/src/test/java/com/futebadosparcas/util/ContrastHelperTest.kt` e `DeepLinkHelperTest.kt` — contraste WCAG e roteamento de deep links.
- `app/src/test/java/com/futebadosparcas/ui/AndroidEnumLabelResourcesTest.kt` — paridade de strings localizadas (PT-BR, EN, ES).

### 14.5 Lista explícita de desvios e pendências

| Item | Status atual / Motivo | Plano de resolução |
| --- | --- | --- |
| **QA manual em aparelho físico** | Ainda não executado um ciclo completo em device físico com **VoiceOver**, **TalkBack**, **Dynamic Type / fonte 200%**, **Reduzir Movimento**, **Reduzir Transparência**, **Aumentar Contraste**, **teclado externo**, **Switch Control / Switch Access** e **Voice Control / Voice Access**. | Executar checklist completo da Seção 15 em aparelho Android (API 36+) e iPhone físico (iOS 26+) antes da próxima submissão de loja. |
| **iPad (`TARGETED_DEVICE_FAMILY = "1"` no iOS)** | `iosApp/project.yml` mantém `TARGETED_DEVICE_FAMILY: "1"` (iPhone-only no lançamento), apesar do rail lateral (`AdaptiveNavigationRail` em `PlatformChrome.kt`) / layout adaptativo no CMP estar pronto para telas largas. Exige entrega de ícones e screenshots específicos de iPad na App Store Connect. | Ao finalizar ícones, capturas de iPad e revisão de layout `>= 600dp` no iPadOS, alterar `TARGETED_DEVICE_FAMILY` para `"1,2"`. |
| **Accessibility Nutrition Labels (App Store Connect)** | Preenchimento manual pendente no portal da App Store Connect; depende da conclusão do QA em aparelho físico para declarar somente recursos verificados. | Preencher no App Store Connect imediatamente após a rodada de QA real em iOS. |
| **Sign in with Apple desabilitado** | Login com Google foi ocultado no iOS (`showGoogleSignIn = getPlatformName() != "iOS"`), mantendo e-mail/senha para não acionar obrigatoriedade pela Diretriz 4.8 nesta etapa (`AppleSignInService.swift` existe como base nativa). | Se Google Sign-In ou Sign in with Apple forem reativados no iOS, acoplar obrigatoriamente a **revogação server-side do token Apple** no fluxo de exclusão de conta (App Store 5.1.1(v)). |
| **Bump `targetSdk = 36 → 37` (Android 17)** | `compileSdk` já está em `37` e `resizeableActivity="true"` ativo, porém `targetSdk` permanece em `36` (exigência vigente em 2026). | Planejar atualização para `targetSdk = 37` antes da janela obrigatória do Google Play em 2027, validando pickers por sessão e restrições de rede/memória do Android 17. |
| **`AppFunctions` (Android 17) e `App Intents` (iOS)** | Ausentes atualmente. São opcionais (**PODE**) e não há integração com IA generativa ou assistentes do sistema priorizada no roadmap atual. | Avaliar apenas se houver demanda futura documentada em spec SDD em `/specs/`. |

---

## 15. Critérios de aceite (checklist de PR e release)

- [ ] Navegação primária com 3 a 5 destinos rotulados (Android 5, iOS 4), sempre visível na raiz, com estado preservado por aba
- [ ] Nenhuma ação depende só de gesto; todo arrasto/swipe tem alternativa visível de toque simples
- [ ] Gestos do sistema (voltar, início, notificações) funcionam sem conflito em todas as telas
- [ ] Voltar preditivo ativo no Android (`enableOnBackInvokedCallback="true"`) e swipe para voltar intacto no iOS
- [ ] Edge-to-edge sem conteúdo coberto por barra do sistema, Dynamic Island ou teclado
- [ ] Funciona em retrato, paisagem, tablet, dobrável e janela redimensionada sem perder estado (`resizeableActivity="true"`, sem trava `portrait`)
- [ ] Alvos de toque `>= 48 dp` (Android) / `>= 44 pt` (iOS) com espaçamento `>= 8 dp`; contraste `>= 4,5:1` (texto) e `>= 3:1` (ícones/UI) nos temas claro, escuro e alto contraste
- [ ] Testado com VoiceOver e TalkBack em aparelho físico
- [ ] Testado com fonte no máximo (200%+), Reduzir Movimento, Reduzir Transparência e Aumentar Contraste
- [ ] Testado com teclado externo, Switch Control / Switch Access e Voice Control / Voice Access
- [ ] Toda tela implementa estados `Loading`, `Empty`, `Error` (com retry) e `Offline` (quando aplicável)
- [ ] Nenhum dado digitado se perde ao voltar, girar ou ir para segundo plano
- [ ] Exclusão de conta funcional dentro do app (`DeleteAccountScreen`) e via link web
- [ ] Permissões pedidas no contexto de uso; app continua utilizável em modo reduzido se negadas
- [ ] Abertura a frio `< 2 s`, rolagem a `>= 60 fps`, sem ANR nem bloqueio da main thread
- [ ] `targetSdk 36+` (`compileSdk 37`) no Android e build com Xcode 26+ / SDK iOS 26+ no iOS
- [ ] Testes automatizados de contrato UX, UI e acessibilidade verdes no CI (`UxRequirements2026ContractTest`, `ContrastHelperTest`, `DeepLinkHelperTest`)

### Status automatizado pré-release (2026-12-02)

- Android `1.47.0` (build `100`) e iOS `1.12.0` (build `35`) entregam a adequação do #4718: navegação adaptativa
  (`< 600dp` barra inferior, `>= 600dp` barra lateral), re-tap na aba ativa, insets de teclado, guias de descarte,
  alternativas por toque para zoom e arrastar, `reduceMotion`, sheets roláveis com botão fechar e rótulos PT/EN/ES.
- Coberto por `UxRequirements2026ContractTest` e `AdaptiveChrome2026Test` no CI.
- **Continua pendente de aparelho físico**: VoiceOver/TalkBack, fonte 200%+, Reduzir Transparência, Aumentar Contraste,
  Switch Control e preenchimento das Accessibility Nutrition Labels na App Store.
