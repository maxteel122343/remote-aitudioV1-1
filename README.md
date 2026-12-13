# CareerHub V1 — Android Nativo, Web Responsivo, Supabase e Cloudflare Workers AI

Aplicacao multi-alvo (**Android Kotlin / Jetpack Compose** e **Web React / TypeScript / Vite**) construida estritamente sobre a especificacao do produto em `ESPECIFICACAO_V1_CAREERHUB.md`, com autenticacao e sincronizacao em **Supabase (Auth + PostgreSQL RLS + Storage privado)** e endpoint server-side de IA em **Cloudflare Workers AI**.

---

## 1. Arquitetura

- **Cliente Android nativo (`app/`)**: Kotlin + Jetpack Compose (Material 3), navegacao principal em 5 destinos (**Hoje, Buscar, Candidaturas, Assistente, Perfil**), cache/sessao local em Room (schema v2) e DataStore, `allowBackup="false"`, geracao/extracao local de PDF 1.4 e DOCX sem sobrescrever o arquivo original.
- **Aplicacao Web responsiva (`web/`)**: React 19 + TypeScript + Vite (sem WebView), com layout adaptativo (barra inferior fixa em telas menores que 768px e rail lateral em desktop), com os mesmos 5 destinos (**Hoje, Buscar, Candidaturas, Assistente, Perfil**) e paridade completa de fluxos e contratos.
- **Backend de dados (`supabase/`)**:
  - `0001_careerhub_v1_schema.sql`: tabelas de catalogo (`sources`, `companies`, `jobs`) e tabelas privadas por usuario (`candidate_profiles`, `saved_jobs`, `saved_searches`, `applications`, `resume_documents`, `resume_versions`, `interview_practice_sessions`, `notifications`, `job_feedback`).
  - `0002_rls_and_storage.sql`: RLS obrigatoria com `auth.uid() = user_id` e bucket privado `resumes` (somente URLs assinadas de curta duracao).
  - `0003_account_deletion_rpc.sql`: funcoes `export_my_careerhub_data()` e `delete_my_careerhub_data()`.
  - `tests/rls_verification.mjs`: verificacao de definicao RLS e teste automatizado de isolamento entre dois usuarios.
- **Endpoint Server-Side de IA (`worker/`)**: Cloudflare Worker (`src/index.ts`, `src/aiPrompts.ts`, `src/resumeExtractor.ts`) expondo `/api/health`, `/api/resume/extract`, `/api/ai/chat`, `/api/ai/interview/question`, `/api/ai/interview/evaluate`, `/api/ai/interview/summarize`, `/api/ai/resume/suggest` e `/api/ai/reflection`. Exige `consentGranted === true`, minimiza payloads e nunca utiliza respostas ficticias em caso de erro.

---

## 2. Matriz de Aderencia a Especificacao

| Requisito (`ESPECIFICACAO_V1_CAREERHUB.md`) | Evidencia / Arquivo(s) |
|---|---|
| Alvo duplo Android + Web com navegacao Hoje, Buscar, Candidaturas, Assistente e Perfil | `app/src/main/java/com/example/MainActivity.kt`, `web/src/App.tsx` |
| Explorar sem conta e exigir login para salvar/sincronizar dados sem migracao silenciosa | `CareerHubViewModel.kt`, `SyncConflictModal` em `web/src/components/Modals.tsx` |
| Autenticacao Supabase (cadastro, login, recuperacao de senha, logout), RLS por `auth.uid()` e bucket privado | `supabase/migrations/0001..0003.sql`, `SupabaseClient.kt`, `web/src/services/supabaseClient.ts` |
| Endpoint server-side Cloudflare Workers AI sem segredos no cliente e sem fallback simulado | `worker/src/index.ts`, `AiRepository.kt`, `web/src/services/aiService.ts` |
| Validacao rigorosa de vagas: `ACTIVE_CONFIRMED` apenas com confirmacao oficial <= 7 dias e URL HTTP(S) valida; agregadores ocultos por padrao | `JobFreshnessValidator.kt`, `LiveJobsService.kt`, `web/src/domain/jobFreshness.ts`, `MatchingEngine.kt` |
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
- `WORKERS_AI_MODEL` (padrao `@cf/meta/llama-3.1-8b-instruct`)
- `ALLOWED_ORIGINS`
- `SUPABASE_SERVICE_ROLE_KEY` (opcional somente no servidor, nunca nos clientes)

---

## 4. Comandos de Build e Testes

```bash
# Testes de contrato RLS e regras de schema Supabase
node --test supabase/tests/rls_verification.mjs

# Testes do Cloudflare Worker (consentimento, minimizacao de payload, extracao PDF/DOCX)
npm --prefix worker test

# Testes de dominio e build de producao da aplicacao Web
npm --prefix web test
npm --prefix web run build

# Testes unitarios e Robolectric do Android
./gradlew :app:testDebugUnitTest
```

---

## 5. Limitacoes Reais e Passos de Deploy

1. **Credenciais vivas pendentes**: neste repositorio nao ha valores configurados para `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `AI_ENDPOINT_URL` nem `CLOUDFLARE_API_TOKEN`. Enquanto essas variaveis nao forem providas em ambiente de deploy:
   - A autenticacao/sincronizacao Supabase e o teste vivo de RLS entre dois usuarios aguardam um projeto Supabase provisionado com as migrations de `supabase/migrations/` aplicadas (veja `SUPABASE_SETUP.md`).
   - As chamadas de IA retornam erro recuperavel explicito (sem respostas simuladas).
2. **Fontes ao vivo de vagas**: as APIs publicas Remotive e Himalayas nao fornecem confirmacao oficial de ATS aberta; por isso, vagas vindas exclusivamente desses agregadores recebem o selo **Disponibilidade nao confirmada** e ficam ocultas das recomendacoes confirmadas ate que fontes oficiais ATS alimentem a tabela `public.jobs`.
3. **OCR de PDF escaneado**: nao faz parte da V1; PDFs baseados apenas em imagem acionam orientacao para colagem manual ou envio de DOCX/PDF textual.
4. **Deploy sugerido**:
   1. Aplicar `supabase/migrations/0001_careerhub_v1_schema.sql`, `0002_rls_and_storage.sql` e `0003_account_deletion_rpc.sql` no projeto Supabase.
   2. Configurar secrets do Worker (`wrangler secret put CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`) e publicar `worker/` com `npx wrangler deploy`.
   3. Preencher `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `AI_ENDPOINT_URL` (e equivalentes `VITE_*`) no ambiente de CI/Secrets e gerar os builds `web/dist` e Android APK/AAB.
   4. Executar o teste vivo de 2 usuarios com `SUPABASE_URL` e `SUPABASE_ANON_KEY` configurados: `node --test supabase/tests/rls_verification.mjs`.

---

## 6. Atribuicoes

Os dados de empresas e job boards em `app/src/main/assets/` e `web/public/data/` sao catalogos comunitarios compilados com preservacao integral dos creditos em `sources/SOURCES.md`, `sources/remote-jobs/LICENSE` e `ATTRIBUTION.txt`. Nao representam vagas ativas confirmadas.
