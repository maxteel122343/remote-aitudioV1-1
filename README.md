# CareerHub V1 — Android Nativo, Web Responsivo, Supabase e Cloudflare Workers AI

Aplicacao multi-alvo (**Android Kotlin / Jetpack Compose** e **Web React / TypeScript / Vite**) construida estritamente sobre a especificacao do produto em `ESPECIFICACAO_V1_CAREERHUB.md`, com autenticacao e sincronizacao em **Supabase (Auth + PostgreSQL RLS + Storage privado)** e endpoint server-side de IA em **Cloudflare Workers AI**.

---

## 1. Arquitetura

- **Cliente Android nativo (`app/`)**: Kotlin + Jetpack Compose (Material 3), navegacao principal em 5 destinos (**Hoje, Buscar, Candidaturas, Assistente, Perfil**), cache local em Room (schema v2), sessao Supabase criptografada com **Android Keystore (AES-256-GCM)** em `EncryptedSessionStore.kt` (sem fallback silencioso para texto simples), `allowBackup="false"`, e geracao/extracao local de PDF 1.4 e DOCX sem sobrescrever o arquivo original.
- **Aplicacao Web responsiva (`web/`)**: React 19 + TypeScript + Vite (sem WebView), com layout adaptativo (barra inferior fixa em telas menores que 768px e rail lateral em desktop), com os mesmos 5 destinos (**Hoje, Buscar, Candidaturas, Assistente, Perfil**) e paridade completa de fluxos e contratos.
- **Backend de dados (`supabase/`)**:
  - `0001_careerhub_v1_schema.sql`: tabelas de catalogo (`sources`, `companies`, `jobs`) e tabelas privadas por usuario (`candidate_profiles`, `saved_jobs`, `saved_searches`, `applications`, `resume_documents`, `resume_versions`, `interview_practice_sessions`, `notifications`, `job_feedback`).
  - `0002_rls_and_storage.sql`: RLS obrigatoria com `auth.uid() = user_id` e bucket privado `resumes` (somente URLs assinadas de curta duracao).
  - `0003_account_deletion_rpc.sql`: funcoes `export_my_careerhub_data()` e `delete_my_careerhub_data()`.
  - `0004_job_expiration_and_rls_hardening.sql`: colunas `expires_at`, `closed_at` e `last_check_status` em `public.jobs`, bloqueio explicito de escrita em tabelas de catalogo para `anon`/`authenticated`, `SET search_path = public, auth` nas funcoes e profundidade estrita de pasta (`<uid>/<arquivo>`) no bucket `resumes`.
  - `tests/rls_verification.mjs`: verificacao estatica de schema/RLS/storage e teste automatizado ao vivo entre dois usuarios (`LIVE_RLS_TEST=1`).
- **API server-side de vagas (`web/api/jobs.ts`)**: expõe feeds públicos e somente leitura em `/api/jobs?source=himalayas|jobicy|remoteok`; Himalayas é paginada no servidor para evitar CORS no navegador. Os destinos upstream são fixos, as respostas são armazenadas em cache na Vercel e a CORS é restrita à produção, previews do projeto e desenvolvimento local.
  - Jobicy e Remote OK são creditados com links diretos nos cards; todas as vagas de agregadores permanecem `UNCONFIRMED`.
- **Cloudflare Worker (`worker/`)**: expõe `/api/health`, `/api/resume/extract`, `/api/ai/chat`, `/api/ai/interview/question`, `/api/ai/interview/evaluate`, `/api/ai/interview/summarize`, `/api/ai/resume/suggest` e `/api/ai/reflection`.
  - As rotas de IA e extração continuam exigindo JWT Supabase válido (`Authorization: Bearer <token>` validado em `SUPABASE_URL/auth/v1/user`), derivam `userId` exclusivamente do token, exigem `consentGranted === true`, validam MIME + magic bytes e aplicam rate limiting distribuído via binding `RATE_LIMITER`.
  - O CORS de todas as rotas continua restrito a `ALLOWED_ORIGINS`.

---

## 2. Matriz de Aderencia a Especificacao

| Requisito (`ESPECIFICACAO_V1_CAREERHUB.md`) | Evidencia / Arquivo(s) |
|---|---|
| Alvo duplo Android + Web com navegacao Hoje, Buscar, Candidaturas, Assistente e Perfil | `app/src/main/java/com/example/MainActivity.kt`, `web/src/App.tsx` |
| Explorar sem conta e exigir login para salvar/sincronizar dados sem migracao silenciosa | `CareerHubViewModel.kt`, `SyncConflictModal` em `web/src/components/Modals.tsx` |
| Sessao Android protegida com Android Keystore + migracao segura de tokens legados | `EncryptedSessionStore.kt`, `SupabaseClient.kt`, `SessionStorageTest.kt` |
| Autenticacao Supabase (cadastro, login, recuperacao de senha, logout), RLS por `auth.uid()` e bucket privado | `supabase/migrations/0001..0004.sql`, `SupabaseClient.kt`, `web/src/services/supabaseClient.ts` |
| Worker protegido (JWT Supabase no servidor, consentimento obrigatorio, CORS restrito, `RATE_LIMITER`, limites/magic bytes) | `worker/src/index.ts`, `worker/src/resumeExtractor.ts`, `worker/wrangler.toml`, `worker/test/worker.test.ts` |
| Validacao rigorosa de vagas: `ACTIVE_CONFIRMED` apenas com confirmacao oficial <= 7 dias, nao expirada (`expires_at`), URL HTTP(S) valida e APIs ATS oficiais (Greenhouse/Lever via `public.sources`); agregadores ocultos por padrao e `404`/`410` -> `CLOSED` | `JobFreshnessValidator.kt`, `LiveJobsService.kt`, `web/src/domain/jobFreshness.ts`, `web/src/services/jobsService.ts` |
| Fluxos completos: onboarding 7 passos + resumo, filtros (`workMode`, `timezone`), buscas salvas, candidaturas + `interviewNotes`, reflexao, entrevista textual e upload/revisao/exportacao PDF/DOCX | `PerfilScreens.kt`, `BuscarScreen.kt`, `CandidaturasScreen.kt`, `ApplicationReflectionScreen.kt`, `InterviewPracticeScreen.kt`, `ResumeScreens.kt`, `ResumeFileManager.kt` e equivalentes em `web/src/components/` |
| Privacidade e seguranca: `allowBackup="false"`, zero logs de conteudo sensivel, exportacao e exclusao completa | `AndroidManifest.xml`, `app/build.gradle.kts`, `.env.example`, `.gitignore` |
| Preservacao de atribuicoes e licencas de `sources/` | `sources/SOURCES.md`, `sources/remote-jobs/LICENSE`, `app/src/main/assets/ATTRIBUTION.txt`, `web/public/data/ATTRIBUTION.txt` |

---

## 3. Configuracao de Variaveis de Ambiente e Secrets (Nomes apenas)

Copie `.env.example` para `.env` localmente (arquivo ja ignorado no `.gitignore`) e nunca armazene valores reais no Git, APK ou bundle Web:

**Clientes (somente configuracao publica — sem segredos privados):**
- `SUPABASE_URL` / `VITE_SUPABASE_URL`
- `SUPABASE_ANON_KEY` / `VITE_SUPABASE_ANON_KEY`
- `AI_ENDPOINT_URL` / `VITE_AI_ENDPOINT_URL`

**Somente Server-Side (`worker/` via `wrangler secret put`):**
- `CLOUDFLARE_ACCOUNT_ID`
- `CLOUDFLARE_API_TOKEN`
- `SUPABASE_URL` (necessaria no Worker para validar JWT via `/auth/v1/user`)
- `SUPABASE_ANON_KEY` (necessaria no Worker para chamar `/auth/v1/user`)
- `WORKERS_AI_MODEL` (padrao `@cf/meta/llama-3.3-70b-instruct-fp8-fast` em `wrangler.toml`)
- `ALLOWED_ORIGINS` (lista separada por virgula das origens Web autorizadas)
- Binding `RATE_LIMITER` (`[[unsafe.bindings]]` `type = "ratelimit"` em `worker/wrangler.toml`)

---

## 4. Comandos de Build e Testes

```bash
# Testes estaticos (e ao vivo com LIVE_RLS_TEST=1) de schema, RLS e Storage Supabase
node --test supabase/tests/rls_verification.mjs

# Testes do Cloudflare Worker (JWT, consentimento, limites, magic bytes, CORS, rate limiting)
npm --prefix worker test

# Testes de dominio e build de producao da aplicacao Web
npm --prefix web test
npm --prefix web run build

# Testes unitarios e Robolectric do Android (Keystore, freshness, ATS, matching, PDF/DOCX)
./gradlew :app:testDebugUnitTest
```

---

## 5. Limitacoes Reais e Passos de Deploy

1. **Credenciais vivas pendentes**: neste repositorio nao ha valores configurados para `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `AI_ENDPOINT_URL` nem `CLOUDFLARE_API_TOKEN`. Enquanto essas variaveis nao forem providas no ambiente de deploy:
   - A autenticacao/sincronizacao Supabase e o teste vivo `LIVE_RLS_TEST=1` aguardam um projeto Supabase provisionado com as 4 migrations de `supabase/migrations/` aplicadas (veja `SUPABASE_SETUP.md`).
   - As chamadas de IA exigem usuario autenticado no Supabase e endpoint Worker publicado com secrets configurados; caso contrario retornam erro recuperavel explicito (sem respostas simuladas).
2. **Fontes oficiais ATS de vagas**: Remotive e Himalayas sao agregadores e recebem apenas **Disponibilidade nao confirmada**. A ingestao oficial de vagas abertas suporta **Greenhouse Board API v1** e **Lever Postings API v0** mediante fontes `active` (`source_type` = `official_ats` ou `company_careers`, `official_confirmation_capable = true`) cadastradas na tabela `public.sources` do Supabase (ou registros oficiais diretamente em `public.jobs`). Enquanto nenhuma fonte oficial estiver cadastrada, a lista de recomendacoes confirmadas exibe estado vazio transparente sem inventar vagas.
3. **Assinatura de release Android (Play Store)**: no ambiente gerenciado deste repositorio, `app/build.gradle.kts` mantem `signingConfig = signingConfigs.getByName("debugConfig")` por restricao do ambiente de build. Antes de publicar APK/AAB em producao na Google Play, configure em CI/ambiente externo uma `signingConfig` de release propria com keystore fora do controle de versao (`release-signing.properties` / `*.jks` ja listados no `.gitignore`).
4. **OCR de PDF escaneado**: nao faz parte da V1; PDFs baseados apenas em imagem acionam orientacao para colagem manual ou envio de DOCX/PDF textual.
5. **Passos manuais para deploy (sem commitar segredos)**:
   1. Aplicar `0001` -> `0004` de `supabase/migrations/` no projeto Supabase (`supabase db push` ou SQL Editor).
   2. Cadastrar em `public.sources` os endpoints oficiais autorizados (`boards-api.greenhouse.io` / `api.lever.co`) para ativar vagas confirmadas.
   3. Configurar no Cloudflare Worker (`cd worker`):
      - `npx wrangler secret put CLOUDFLARE_ACCOUNT_ID`
      - `npx wrangler secret put CLOUDFLARE_API_TOKEN`
      - `npx wrangler secret put SUPABASE_URL`
      - `npx wrangler secret put SUPABASE_ANON_KEY`
      - ajustar `ALLOWED_ORIGINS` em `wrangler.toml` ou secret, e publicar com `npx wrangler deploy`.
   4. Preencher `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `AI_ENDPOINT_URL` (e equivalentes `VITE_*`) no ambiente de build e gerar `web/dist` e o build Android.
   5. Rodar `LIVE_RLS_TEST=1 SUPABASE_URL=... SUPABASE_ANON_KEY=... node --test supabase/tests/rls_verification.mjs` contra projeto Supabase de teste.

---

## 6. Atribuicoes

Os dados de empresas e job boards em `app/src/main/assets/` e `web/public/data/` sao catalogos comunitarios compilados com preservacao integral dos creditos em `sources/SOURCES.md`, `sources/remote-jobs/LICENSE` e `ATTRIBUTION.txt`. Nao representam vagas ativas confirmadas.
