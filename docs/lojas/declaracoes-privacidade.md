# Futeba: declarações de privacidade nas lojas

**Rascunho de 26/12/2026, ainda não enviado.** Enviar só com o OK do Renan. Conferido no código Android da versão 1.60.0 (tag `android-v1.60.0`), na política 2.1 e na página pública do Google Play.

## Google Play: Segurança dos dados

Hoje a página pública declara só e-mail, nome, fotos e ID do dispositivo.

| Pergunta | Resposta |
|---|---|
| O app coleta ou compartilha dados? | Sim |
| Dados criptografados em trânsito? | Sim |
| O app permite criar conta? | Sim |

Os dados abaixo são coletados e **não** compartilhados, salvo quando indicado. O Firebase guarda em nosso nome.

| Tipo no formulário | O que é | Opcional? | Finalidades |
|---|---|---|---|
| Nome | Nome e apelido | Não | Funcionalidade, Conta |
| E-mail | Login | Não | Funcionalidade, Conta |
| IDs de usuários | Identificador da conta, também enviado ao Crashlytics | Não | Funcionalidade, Conta, Análise |
| Número de telefone | Verificação por SMS | Não | Conta, Prevenção de fraude |
| Outras informações pessoais | CPF, data de nascimento e gênero | Não, por causa do CPF | Prevenção de fraude, Funcionalidade |
| Informações de saúde ou condicionamento físico | Altura e peso | Sim | Funcionalidade |
| Local aproximado e local exato | Jogadores próximos e check-in | Sim | Funcionalidade |
| Outras mensagens no app | Conversas diretas e de grupo | Sim | Funcionalidade |
| Fotos | Perfil, álbum, mural e locais | Sim | Funcionalidade |
| Vídeos | Vídeos dos jogos e do mural | Sim | Funcionalidade |
| Outras informações financeiras | Caixa do grupo e comprovantes | Sim | Funcionalidade |
| Interações com o app | Telas e eventos do Analytics; anúncios | Não | Análise, Publicidade |
| Outro conteúdo gerado pelo usuário | Mural, avaliações e comentários | Sim | Funcionalidade |
| Outras ações | Jogos, presenças, votos e estatísticas | Não | Funcionalidade |
| Registros de falhas e Diagnóstico | Crashlytics e Performance | Não | Análise |
| ID do dispositivo ou outros IDs | Notificações e anúncios. **Também compartilhado**, com o AdMob | Não | Funcionalidade, Publicidade, Prevenção de fraude |

**CPF:** o app envia o número ao servidor na função `verifyCpf`. Guardar só o código irreversível não dispensa a declaração.

**Anúncios:** o SDK do AdMob também coleta e **compartilha** local aproximado, interações e diagnóstico. Marcar esses três também como compartilhados, para publicidade, análise e prevenção de fraude. Fonte: [dados do AdMob](https://developers.google.com/admob/android/privacy/play-data-disclosure).

**Compras:** não declarar. O estado da assinatura fica no aparelho.

## App Store: Privacidade do app

A página pública já declara contato, telefone, saúde, localização precisa, fotos ou vídeos, conteúdo e identificadores. Este documento **não** confere o código do iPhone. Antes de mudar, verificar se faltam:
- Informações financeiras → Outras informações financeiras (caixa do grupo);
- Diagnóstico e Dados de uso.

## Para o Renan decidir ou conferir
1. **Microfone e áudio:** o manifesto pede `RECORD_AUDIO` e `READ_MEDIA_AUDIO`, mas nenhuma tela usa o gravador (`VoiceRecordButton` não é chamado). Recomendo tirar as duas permissões no próximo build. Por isso não há áudio na tabela.
2. **Opcional ou não:** confirmar no app se telefone e CPF podem ser adiados. Se puderem, a resposta muda.
3. **Exclusão da conta:** conferir no Console o caminho no app e o link.
4. **Revisão jurídica:** CPF, localização e dados de menores (o app aceita 13+).

Regras: [Segurança dos dados](https://support.google.com/googleplay/android-developer/answer/10787469) e [rótulos da Apple](https://developer.apple.com/app-store/app-privacy-details/).
