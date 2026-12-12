# CareerHub V1 (Android)

Aplicativo Android nativo desenvolvido em **Kotlin** e **Jetpack Compose (Material 3)** a partir da especificacao do **CareerHub V1** (`ESPECIFICACAO_V1_CAREERHUB.md`) e dos catalogos de referencia preservados em `app/src/main/assets/`.

## Funcionalidades implementadas

- **Hoje (`HojeScreen`)**: saudacao, busca rapida com envio para `Buscar`, resumo editavel do perfil de busca, proxima acao aprovada, atalho de candidaturas em andamento, sino de notificacoes internas e ate 3 recomendacoes ativas confirmadas (<= 7 dias).
- **Buscar (`BuscarScreen`)**: busca ao vivo em fontes publicas (Remotive e Himalayas), desduplicacao, regra estrita de atualidade de 7 dias (`Ativa confirmada` vs. `Disponibilidade nao confirmada` oculta por padrao), elegibilidade geografica explicita (`Confirmado`, `Nao informado`, `Possivel incompatibilidade`), filtros detalhados, buscas salvas com alertas internos opt-in, vagas salvas, 49 job boards (incluindo 9 brasileiros) e 751 perfis factuais de empresas remotas.
- **Detalhe da Vaga e da Empresa (`JobDetailScreen`, `CompanyDetailScreen`)**: transparencia de fonte, faixa salarial exibida como `Nao informado` quando ausente, confirmacao explicita antes de abrir navegador externo e dialogo manual ao retornar (nunca marca candidatura como enviada automaticamente).
- **Candidaturas (`CandidaturasScreen`, `ApplicationReflectionScreen`)**: pipeline manual (`Salva`, `Candidatura enviada`, `Em analise`, `Entrevista`, `Oferta`, `Encerrada`), detalhes opcionais de entrevista com lembrete interno e reflexao pos-candidatura sem inferencias inventadas.
- **Assistente, Entrevista e Curriculos (`AssistenteScreen`, `InterviewPracticeScreen`, `ResumeHubScreen`, `ResumeReviewScreen`, `ResumeEditorScreen`)**: fluxo completo de consentimento contextual, chat de carreira, simulacao textual de entrevista com feedback STAR (sem salvar transcricao por padrao), importacao de PDF/DOCX via `OpenDocument` com tela de revisao/colagem manual e editor em `pt-BR` / `English` com exportacao local para PDF (`PdfDocument`) e DOCX (`ZipOutputStream`) sem sobrescrever o arquivo original.
- **Perfil, Onboarding e Privacidade (`PerfilScreen`, `OnboardingScreen`, `NotificationsScreen`)**: onboarding progressivo de 7 passos (todos pulaveis) com resumo final editavel, controle de consentimento, exportacao JSON local e exclusao total de dados locais.

## Armazenamento, IA e limitacoes conhecidas

- **Persistencia local**: o usuario recusou a configuracao do Firebase durante o setup do projeto; por isso, todos os dados do candidato (perfil, vagas salvas, buscas, candidaturas, curriculos e sessoes) sao armazenados localmente no dispositivo com **Room (SQLite)**. Nao ha autenticacao ou sincronizacao na nuvem nesta versao.
- **Recursos de IA (modo placeholder)**: a utilizacao do Gemini em aplicativos Android construidos no AI Studio requer **Firebase (Firebase AI Logic)**. Como o Firebase nao foi habilitado, a interface `AiRepository` utiliza uma implementacao placeholder (`PlaceholderAiRepository`) que exibe respostas de exemplo claramente identificadas e um aviso no aplicativo informando que os recursos de IA requerem Firebase.
- **Importacao de PDF escaneado**: arquivos PDF sem texto selecionavel (imagem) acionam o estado de texto nao extraivel com orientacao para colagem manual na tela de revisao.
- **Atribuicao das fontes**: os catalogos em `app/src/main/assets/` preservam os creditos e licencas descritos em `app/src/main/assets/ATTRIBUTION.txt`, `sources/SOURCES.md` e `sources/remote-jobs/LICENSE`.
