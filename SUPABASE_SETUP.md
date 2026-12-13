# Supabase Setup — CareerHub V1

Este guia explica como provisionar o backend **Supabase** (PostgreSQL, Auth e Storage privado) usado pelos alvos **Android** e **Web** do CareerHub V1.

> **Fonte unica de verdade:** o schema, RLS, triggers e bucket privado estao versionados exclusivamente em `supabase/migrations/`. Nao ha schema paralelo neste arquivo.

## 1. Pre-requisitos

- Projeto Supabase limpo (recomendado para desenvolvimento/teste).
  - **Preflight em projeto existente:** antes de aplicar as migrations em um banco nao vazio, verifique se nao ha conflito de nomes nas tabelas `sources`, `companies`, `jobs`, `candidate_profiles`, `saved_jobs`, `saved_searches`, `applications`, `resume_documents`, `resume_versions`, `interview_practice_sessions`, `notifications`, `job_feedback` ou no bucket `resumes`. Os scripts nao executam `DROP` destrutivo de tabelas.
- Supabase CLI (`supabase`) ou acesso ao SQL Editor do painel Supabase.
- Node.js 20+ (para executar a verificacao automatizada de RLS).

## 2. Ordem de aplicacao das migrations

Execute os arquivos abaixo **exatamente nesta ordem**:

1. `supabase/migrations/0001_careerhub_v1_schema.sql` — tabelas de catalogo, tabelas privadas por usuario, indices, constraints e triggers `updated_at`.
2. `supabase/migrations/0002_rls_and_storage.sql` — ativacao de Row Level Security (RLS), politicas por `auth.uid()` e criacao do bucket privado `resumes` com limite de 10 MB e MIME types permitidos (`application/pdf` e `.docx`).
3. `supabase/migrations/0003_account_deletion_rpc.sql` — funcoes `export_my_careerhub_data()` e `delete_my_careerhub_data()` com `SECURITY INVOKER`.
4. `supabase/migrations/0004_job_expiration_and_rls_hardening.sql` — colunas `expires_at`, `closed_at` e `last_check_status` em `public.jobs`, bloqueio explicito de escrita em tabelas de catalogo por `anon`/`authenticated`, `SET search_path = public, auth` nas funcoes e profundidade estrita de pasta (`<uid>/<arquivo>`) no bucket `resumes`.

### Via Supabase CLI

```bash
supabase link --project-ref <SEU_PROJECT_REF>
supabase db push
```

### Contingencia manual (SQL Editor)

1. Abra **SQL Editor** no painel do projeto Supabase de teste/desenvolvimento.
2. Copie e execute o conteudo integral de `supabase/migrations/0001_careerhub_v1_schema.sql`.
3. Copie e execute o conteudo integral de `supabase/migrations/0002_rls_and_storage.sql`.
4. Copie e execute o conteudo integral de `supabase/migrations/0003_account_deletion_rpc.sql`.
5. Copie e execute o conteudo integral de `supabase/migrations/0004_job_expiration_and_rls_hardening.sql`.

## 3. Variaveis de ambiente (sem expor segredos)

Configure apenas a URL do projeto e a chave publica (`anon`) nos clientes Android e Web (veja `.env.example`):

- Android / BuildConfig: `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `AI_ENDPOINT_URL`
- Web / Vite: `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`, `VITE_AI_ENDPOINT_URL`

**Nunca** inclua `SUPABASE_SERVICE_ROLE_KEY` ou `CLOUDFLARE_API_TOKEN` no codigo cliente, `.env.example`, APK ou bundle Web.

## 4. Configuracao de Auth

No painel **Authentication -> Providers -> Email**:
- Habilite Email/Password sign-up e sign-in.
- Configure as **Redirect URLs** de recuperacao de senha para incluir a URL do app Web (por exemplo `http://localhost:5173` e sua URL publicada).

## 5. Validacao de RLS com dois usuarios

### Teste estatico das migrations (offline)
```bash
node --test supabase/tests/rls_verification.mjs
```

### Teste ao vivo contra projeto Supabase de teste (dois usuarios reais)
Defina `SUPABASE_URL`, `SUPABASE_ANON_KEY` e opcionalmente `TEST_USER_A_EMAIL` / `TEST_USER_A_PASSWORD` e `TEST_USER_B_EMAIL` / `TEST_USER_B_PASSWORD` (ou deixe o script criar dois usuarios temporarios quando o cadastro estiver aberto) e rode:

```bash
LIVE_RLS_TEST=1 node --test supabase/tests/rls_verification.mjs
```

O teste confirma que:
- Usuario A grava perfil, candidatura, busca salva e documento em `resumes/<uid_a>/...`;
- Usuario B nao consegue ler, inserir em nome do Usuario A, gerar URL assinada, fazer upload na pasta do Usuario A ou excluir arquivos do Usuario A;
- Usuario autenticado e anonimo nao conseguem escrever em tabelas de catalogo (`public.jobs`), e anonimo nao le tabelas privadas.
