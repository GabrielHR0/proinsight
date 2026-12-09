# Plano de Validação Modular e Commits

> **Data:** 2026-12-07
>
> **Working tree:** várias features misturadas sobre o commit `b1aa360`
>
> **Objetivo:** validar cada módulo separadamente com testes reais (integração, E2E, probe ao vivo e cenários manuais) e só então criar o commit correspondente.
>
> **Status:** aguardando aprovação da divisão. Nenhum commit de código será feito antes da aprovação do módulo.

---

## 1. Regras do processo

1. **Unidade de validação = unidade de commit.** Não será usado "commit único porque está tudo relacionado".
2. **Teste unitário não é gate de módulo.** Unitários continuam sendo executados no gate final, mas a aceitação usa:
   - testes de integração reais (`*IT`) contra MongoDB real;
   - testes E2E (`*E2EIT`) contra HTTP real;
   - `scripts/live-validation/run_validation.py` executado ao vivo;
   - `scripts/security-probe/probe.py` executado ao vivo;
   - cenário manual executado e confirmado por você.
3. **Nenhum commit com árvore suja de outro módulo.** O recorte do módulo será isolado com staging por trechos e `git stash --keep-index -u` durante a validação.
4. **Nenhum commit quebrado.** Se o recorte não compilar por dependência de outro módulo, os módulos serão agrupados; não será criado um commit intermediário que não builda.
5. **Você participa do aceite.** Cada módulo tem uma seção "Você valida". Sem seu `APROVADO Mxx`, não há commit.
6. **Sem push e sem commit de módulo ainda não aprovado.**
7. **Evidências por módulo:** guardar em `target/validation/Mxx/` os JSONs do probe, saída dos testes e observações do cenário manual. Essa pasta é descartável e não entra no commit.
8. **Sem segredos no repositório.** Commands abaixo usam variáveis de ambiente.

### 1.1 Pré-condições

```powershell
docker compose -f docker/docker-compose.yml up -d
docker compose -f docker/docker-compose.yml ps
$env:SPRING_PROFILES_ACTIVE = "local"
```

Para o probe e o harness live, exportar localmente (nunca versionar):

```powershell
$env:PROINSIGHT_ADMIN_EMAIL = "admin@proinsight.com"
$env:PROINSIGHT_ADMIN_PASSWORD = "<senha-local>"
$env:PROINSIGHT_CAPTCHA_TOKEN = "dev-captcha-ok"
$env:JWT_SECRET = "<jwt-secret-local>"
```

### 1.2 Harness live reutilizável

`scripts/live-validation/` é a base black-box compartilhada por M01–M09. Ele usa
HTTP real, atores isolados, CPF/CNPJ válidos, checks e relatório JSON. Cada
módulo adiciona um cenário e reutiliza `lv_harness.py`; o relatório fica em
`target/validation/Mxx/live.json`.

```powershell
python scripts/live-validation/run_validation.py `
  --scenario m01 `
  --base http://localhost:8080 `
  --report target/validation/M01/live.json
```

Resultado da primeira execução do M01: **62 PASS, 0 FAIL, 1 WARN** (compra sem
cobrança, dívida #31). O harness e o cenário M01 entram no commit M01 para ficarem
disponíveis aos módulos seguintes.

---

## 2. Estado de referência atual

O working tree completo já passou em:

- `./mvnw clean verify`: **519 unitários + 244 ITs**, 0 falhas;
- probe ao vivo full: **97 checks, 96 PASS, 0 FAIL, 1 SKIP** (`A17`, por falta de API key válida).

Isso **não substitui** a validação por módulo: o tree completo pode esconder dependências entre features. A validação modular prova cada recorte sem as demais alterações.

O `A17` só será aceito como skip no baseline. No módulo de API keys ele precisa ser executado com `--api-key` e `--api-key-tenant`, com resultado **PASS**.

---

## 3. Visão geral dos módulos e ordem

| Ordem | ID | Módulo | Commit proposto | Depende de |
|---|---|---|---|---|
| 1 | M00 | Limpeza documental e este plano | `docs: define modular validation plan and remove obsolete docs` | - |
| 2 | M01 | Fundação SaaS: identidade, sessão, tenants, planos e entitlements | `feat: add tenant identity session and entitlement foundation` | M00 |
| 3 | M02 | Plataforma: erro RFC 7807, Mongo resiliente, backpressure e observabilidade | `feat: harden platform errors and MongoDB resilience` | M01 |
| 4 | M03 | Onboarding, convites, membros e administração de sistema | `feat: add onboarding invites and system administration` | M01, M02 |
| 5 | M04 | Integridade documental: CPF/CNPJ, perfil e anti-enumeração | `feat: enforce document integrity and anti-enumeration` | M01, M03 |
| 6 | M05 | Clientes, avaliações, catálogo de protocolos e transações | `feat: harden client and assessment workflows` | M01-M04 |
| 7 | M06 | Captcha após falhas de autenticação | `feat: require captcha after authentication failures` | M01, M02, M05 |
| 8 | M07 | Paginação por cursor nas listagens | `feat: add cursor pagination to list endpoints` | M01-M06 |
| 9 | M08 | Harness black-box: probe de segurança e suítes E2E | `test: add live security probe and E2E harness` | M01-M07 |
| 10 | M09 | Blueprint do laudo A4 e seed de demonstração | `docs: add A4 assessment report blueprint` | M05 |

> **Importante:** M01 é maior porque o estado atual tem fortes dependências circulares entre sessão, registro, tenants e planos. Tentar separar isso em commits que compilam isoladamente exigiria refatoração de código não solicitada. O restante é dividido por fatias verticais.

---

## 4. Detalhamento por módulo

### M00 — Limpeza documental e plano

**Escopo**
- Este documento.
- Remoção dos Markdown obsoletos listados na seção 7.
- Atualização de `AGENTS.md` e `docs/technical-debt.md` para o estado atual.

**Validação real**
- Conferir que todos os links internos de `AGENTS.md` apontam para arquivos existentes.
- Conferir que o plano não contém segredo nem caminho externo obrigatório.
- `git diff --check`.

**Você valida**
- Leitura da divisão dos módulos e confirmação da ordem/agrupamento.

**Commit**
- Somente documentação; não entra código nem teste.

---

### M01 — Fundação SaaS: identidade, sessão, tenants, planos e entitlements

**Por que este módulo é maior**
- `RegistrationService`, `AuthController`, `TenantService`, `AcademiaService`, `SecurityConfig`, E2E base e repositórios compartilhados possuem trechos de vários fluxos.
- Separação prematura geraria commits que não compilam ou que não conseguem autenticar.

**Escopo principal**
- Autenticação e sessão:
  - `config/JwtTokenProvider.java`, `config/JwtAuthenticationFilter.java`, `config/ApiKeyAuthenticationFilter.java`;
  - `service/AuthTokenService.java`, `service/RefreshTokenService.java`;
  - `service/PasswordChangeService.java`, `service/PasswordResetService.java`, `service/PasswordResetNotifier.java`;
  - `api/handler/InvalidRefreshTokenException.java`;
  - trechos de `api/controller/api/v1/AuthController.java`;
  - `UserDocument`, `CustomUserDetails`, `UserPermissionService`, `CustomUserDetailsService`;
  - `RefreshTokenDocument`, `RevokedTokenDocument`, `PasswordResetTokenDocument` e índices TTL.
- Tenant e organização:
  - `TenantDocument`, `TenantType`, `TenantRepository`, `TenantMapper`, `TenantService`, `TenantController`;
  - `TenantContext`, `TenantContextFilter`, `TenantRateLimiterFilter`, `AuthorizationService`;
  - `AcademiaService`, `AcademiaDocument`, `AcademiaMapper`, `Meeting`/`MinhaAcademiaRequest` conforme o recorte atual.
- Planos, preços e entitlements:
  - `PlanDocument`, `PlanPriceDocument`, `DiscountRule`, `PriceSnapshot`, `UsageCounter`, `TenantEntitlement`, `EntitlementSource`;
  - enums `BillingCycle`, `DiscountTrigger`, `DiscountType`, `FeatureKey`;
  - `PlanRepository`, `PlanPriceRepository`, `EntitlementService`;
  - `PlanInitializer`, `PlanPriceInitializer`;
  - `PlanController`, `PlanPriceController` (sem os trechos de paginação, que ficam em M07);
  - `PricingContext`, `PriceCalculationResult`, `domain/util/DocumentNumberUtils`.
- Migração de dados e base de validação:
  - `IndexInitializer`;
  - `E2ETestBase` mínimo necessário para autenticação/tenant;
  - `TestDocumentGenerator`;
  - `scripts/live-validation/` (harness compartilhado e cenário `m01`).
- Dependências transversais incorporadas ao recorte compilável:
  - `api/pagination/`, `PageResponse` e testes, pois `TenantController` e
    `PlanController` já os consomem;
  - captcha (`CaptchaProperties`, `CaptchaService`, filtros e configuração),
    pois `AuthController` e `SecurityConfig` já o referenciam.
  - Esses trechos também serão validados em M06/M07 pelos comportamentos
    específicos; se o staging provar que não podem ser isolados sem quebrar o
    build, os módulos serão agrupados conforme a regra 4.

**Testes reais**
- ITs focados: `AuthIntegrationIT`, `AuthorizationFlowsIT`, `AutorizacaoFluxosIT`, `TenantIsolationIT`, `SystemIT`, `TransactionRollbackIT`.
- E2E aplicáveis após o recorte: `RefreshTokenAndSessionLifecycleE2EIT`, `TenantAcademiaUnificationE2EIT`.
- Probe:
  - áreas `AUTHN-401`, `REFRESH`, `DEACTIVATE`, `TENANT-DEACT`, `PERSONAL/ACAD`, `ORACULO`;
  - IDs mínimos: `C1-C10`, `D2-D6`, `G1-G3`, `E9-E17`, `E22`, `F1-F7`.

**Você valida**
1. Login com usuário real; refresh; logout; reuso do refresh deve falhar.
2. Criar tenant ACADEMIA e PERSONAL_AUTONOMO; confirmar trial, seats e bloqueios de tipo.
3. Dois tenants A/B: usuário de A não lê nem altera B via header forjado.
4. Ativar/desativar conta e confirmar invalidação imediata de JWT/refresh.
5. Confirmar que troca/reset de senha revoga sessões antigas.

**Commit**
- `feat: add tenant identity session and entitlement foundation`

---

### M02 — Plataforma: erro RFC 7807, Mongo resiliente, backpressure e observabilidade

**Escopo principal**
- `api/handler/GlobalExceptionHandler.java` (parte de 400/401/403/404/406/409/415/422/503/500);
- `config/ProblemSecurityExceptionHandler`, `config/PublicEndpointMatcher`;
- `config/MongoConfig`, `config/MongoTransactionConfig`, `infrastructure/transaction/MongoTransactionExecutor`;
- `config/BackpressureFilter`;
- `config/WebConfig`, trechos de `SecurityConfig` de actuator/headers;
- `application.properties`, `logback-spring.xml`;
- `IndexInitializer` (parte de índices).

**Testes reais**
- `MongoPropertiesBindingIT`, `SecurityHeadersIT`, `UnauthenticatedAndAuthEntryE2EIT`.
- `GlobalExceptionHandlerTest`/`ProblemSecurityExceptionHandlerTest` apenas como regressão complementar, não como gate.
- Probe: áreas `ACTUATOR`, `AUTHN-401`; IDs `A7`, `A16`, `E26`.

**Você valida**
1. Parar o MongoDB e confirmar `503` rápido, sem stack trace na resposta; subir e confirmar recuperação.
2. Enviar `Accept: application/xml` e confirmar `406 application/problem+json`.
3. Acessar `/actuator/health` anônimo (`200`) e `/actuator/prometheus` anônimo (`401`) / usuário comum (`403`) / SUPER_ADMIN (`200`).
4. Confirmar que headers de segurança e `Cache-Control: no-store` continuam presentes.

**Commit**
- `feat: harden platform errors and MongoDB resilience`

---

### M03 — Onboarding, convites, membros e administração de sistema

**Escopo principal**
- `OnboardingController`, `OnboardingService`, `OnboardingAcademiaRequest`, `OnboardingPersonalRequest`, `OnboardingResponse`;
- `TenantInviteDocument`, `TenantInviteRepository`, `TenantInviteService`, `CreateInviteRequest`, `JoinInviteRequest`, `TenantInviteResponse`;
- endpoints de membros/invites em `TenantController` e trechos de `TenantService`;
- `AdminUserController`, `SysManagementController`, `SysManagementAccessInterceptor`;
- `SysUserDetailResponse`, `SysTenantSummaryResponse`, `AdminUserResponse`, `SysAssignPlanRequest`;
- partes de `UserService`/`UserPermissionService` de papéis, membros e remoção/reativação;
- `RegistrationService` (parte de onboarding, sem a validação de CPF que fica em M04).

**Testes reais**
- `OnboardingAndInviteIT`, `TenantAcademiaUnificationE2EIT`, `RealWorldJourneysE2EIT`, `AuthorizationSecurityIT`.
- Probe: áreas `PERSONAL/ACAD`, `RBAC`, `WORKFLOW`; IDs `E18-E21`, `E23-E24`, `F1-F7`, `T4-J1`, `T4-J2`, `T4-J3`.

**Você valida**
1. Onboarding ACADEMIA e PERSONAL_AUTONOMO.
2. Criar convite, entrar, atingir limite de seats e confirmar bloqueio do 6º membro.
3. Remover membro e confirmar perda de acesso imediata.
4. Tentar convite com `super_admin_role` e confirmar bloqueio.
5. `/sys-mgmt/v1/*`: `401` anônimo, `404` para não-SUPER_ADMIN, `200` para SUPER_ADMIN.

**Commit**
- `feat: add onboarding invites and system administration`

---

### M04 — Integridade documental: CPF/CNPJ, perfil e anti-enumeração

**Escopo principal**
- `domain/util/DocumentNumberUtils` (parte restante);
- `RegisterRequest`, `UserRequest`, `UpdateProfileRequest`, `ClienteComImcRequest`, `ClienteRequest`, `AcademiaRequest`, `MinhaAcademiaRequest`;
- `MeResponse` e campos de CPF/CNPJ;
- `RegistrationService` (mensagem genérica e normalização);
- `ClienteDocument`, `ClienteRepository`, `ClienteMapper`;
- `UserDocument`, `UserRepository`, `UserMapper`, `UserService`;
- índices de unicidade de CPF de usuário e CPF por academia.

**Testes reais**
- `MandatoryCpfModelingE2EIT`, `InputValidationSecurityIT`, `AuthIntegrationIT`, `OnboardingAndInviteIT`.
- Probe: áreas `CPF/MODELO`, `ENUM-A1`, `ISOLAMENTO`; IDs `B1-B15`, `E2-E6`.

**Você valida**
1. Registro sem CPF, CPF vazio, repetido e DV inválido: `400`.
2. CPF formatado e sem máscara representam o mesmo documento; duplicidade global de usuário retorna `409`.
3. Duplicidade de cliente é por academia; o mesmo CPF pode existir em outra academia.
4. CNPJ inválido rejeitado em onboarding, criação de academia e self-update.
5. Duplicidade de e-mail, userName e CPF no registro retorna status e mensagem genérica idênticos.

**Commit**
- `feat: enforce document integrity and anti-enumeration`

---

### M05 — Clientes, avaliações, catálogo de protocolos e transações

**Escopo principal**
- `ClienteController`, `ClienteService`, `PreAvaliacaoService`, `HistoricoAvaliacoesService`;
- `AvaliacaoController`, `AvaliacaoService`, handlers IMC/VO2Max/Funcional;
- `ProtocoloHubController`, `ProtocoloHubService`, `ProtocoloAvaliacaoInitializer`;
- `TabelasClassificacaoController`, `TabelaClassificacaoInitializer`;
- documentos e mappers de cliente/avaliação/composite;
- correções de domínio: `TesteVo2MaxCooper`, `TesteVo2MaxEsteiraIncremental`, `AvaliacaoVo2MaxEsteiraIncremental`, `ClassificacaoLegivel`, percentis;
- `docker/seed-laudo-data.js` não entra aqui; fica em M09.

**Testes reais**
- `ClienteComImcIT`, `AvaliacaoFisicaIntegrationIT`, `AvaliacaoIntegrationIT`, `AvaliacaoFuncionalIT`, `ProtocoloHubServiceIT`, `PolymorphicRaizPersistenceIT`, `TabelaClassificacaoIntegrationIT`, `TransactionRollbackIT`, `RealWorldJourneysE2EIT`.
- Probe: áreas `ISOLAMENTO`, `WORKFLOW`, `IDOR`, `ERROR-400`; IDs `E1-E8`, `E25-E27`, `T4-J1`, `T4-J2`.

**Você valida**
1. Criar cliente com IMC em uma única chamada e consultar histórico.
2. Executar Cooper, Esteira Incremental, IMC e avaliação funcional; conferir classificação e percentil.
3. Falha proposital no segundo passo de `com-imc` não deixa cliente órfão (rollback real).
4. Cliente/avaliação de outro tenant retorna `403/404`, nunca `200`.
5. Quota mensal de avaliações é consumida uma vez e bloqueia ao exceder.

**Commit**
- `feat: harden client and assessment workflows`

---

### M06 — Captcha após falhas de autenticação

**Escopo principal**
- `config/CaptchaProperties`, `service/CaptchaService`, `api/handler/CaptchaRequiredException`;
- `config/LoginRateLimiterFilter`, `service/RateLimitService`, `service/LoginLockoutService`;
- trechos de `AuthController`, `SecurityConfig`, `GlobalExceptionHandler`;
- configuração `app.captcha.*` em `application.properties`, `application-local.properties.example`, `application-test.properties`;
- ajustes do probe para `428` e `X-Captcha-Token`.

**Testes reais**
- `RateLimitSecurityIT`, `RefreshTokenAndSessionLifecycleE2EIT` (`T2-F2-02`, `T2-F2-03`), `RealWorldJourneysE2EIT` (`T4-J5`), `AuthIntegrationIT` (testes de rate limit).
- Probe:
  - `--area FORGOT-RL`;
  - `--id C12 --test-rate-limit`;
  - run de refresh com retry de captcha;
  - validação de `X-Captcha-Required`, ausência de `Retry-After` e `Cache-Control: no-store`.

**Você valida**
1. Errar login 10 vezes.
2. Na 11ª, receber `428` com `X-Captcha-Required: true`, sem `Retry-After` e sem espera de 1 minuto.
3. Sem token de captcha, 11ª continua `428`; com token dev válido, a autenticação segue imediatamente (credencial correta `200`, incorreta `401`).
4. Captcha inválido retorna `428`.
5. Fluxo não-auth continua usando `429` normal; ativar/desativar captcha por configuração não derruba a aplicação.

**Commit**
- `feat: require captcha after authentication failures`

---

### M07 — Paginação por cursor

**Escopo principal**
- `api/pagination/CursorCodec`, `PageQuery`, `PaginationSupport`;
- `api/dto/response/PageResponse`;
- trechos de listagem de `AcademiaController`, `AdminUserController`, `ClienteController`, `PlanController`, `PlanPriceController`, `ProtocoloHubController`, `TabelasClassificacaoController`, `TenantController`, `SysManagementController`;
- `E2ETestBase.getList` e adaptações de IT/E2E;
- `probe.py` nos pontos de listagem;
- item #33 de `docs/technical-debt.md`.

**Testes reais**
- ITs que exercitam listas: `OnboardingAndInviteIT`, `TenantIsolationIT`, `AuthIntegrationIT`, `ClienteComImcIT`.
- E2E com `getList` desembrulhando `content`.
- Script real obrigatório (criar antes do commit, se ainda não existir): `scripts/validation/pagination_smoke.py`:
  - cria N recursos em banco descartável;
  - percorre páginas via `nextCursor`;
  - valida ausência de duplicatas, `hasMore`, `totalElements`, `limit` clamp `1..100`, cursor inválido `400`;
  - valida isolamento por tenant.

**Você valida**
1. Abrir uma listagem paginada no cliente e navegar página 1 → 2 → 3 sem duplicar/omitir itens.
2. Confirmar que a última página retorna `hasMore=false` e `nextCursor` ausente.
3. Enviar cursor inválido e confirmar `400 application/problem+json`.
4. Confirmar que o contrato novo (`content`, `nextCursor`) está documentado como breaking change para clientes antigos.

**Commit**
- `feat: add cursor pagination to list endpoints`

---

### M08 — Harness black-box: probe e suítes E2E

**Escopo principal**
- `scripts/security-probe/` (código-fonte `probe.py`, baseline e instruções; excluir `__pycache__`, `threaddump.txt` e artefatos locais);
- evolução dos cenários de `scripts/live-validation/` para os demais módulos;
- suítes `src/test/java/com/prosup/proinsight/e2e/`;
- `SecurityITBase`, `E2ETestBase` (parte final de helpers);
- `testutil/`;
- renomeação/consolidação dos testes Mongo de `*Test` para `*IT`.

**Validação real**
- Executar probe full com JWT secret e, para fechar `A17`, API key válida:

```powershell
python scripts/security-probe/probe.py `
  --base http://localhost:8080 `
  --actuator-base http://localhost:8081 `
  --log-file logs/proinsight.log `
  --admin-email $env:PROINSIGHT_ADMIN_EMAIL `
  --admin-password $env:PROINSIGHT_ADMIN_PASSWORD `
  --jwt-secret $env:JWT_SECRET `
  --api-key $env:PROINSIGHT_API_KEY `
  --api-key-tenant $env:PROINSIGHT_API_KEY_TENANT `
  --captcha-token dev-captcha-ok `
  --test-rate-limit `
  --json target/validation/M08/probe.json
```

**Você valida**
- Aprovar o relatório final: `FAIL=0`; `A17` obrigatoriamente `PASS`, não `SKIP`.
- Confirmar que nenhum teste foi desativado/ignorado sem justificativa aprovada.

**Commit**
- `test: add live security probe and E2E harness`

---

### M09 — Blueprint do laudo A4 e seed de demonstração

**Escopo**
- `docs/blueprint-laudo-a4.md`;
- `docker/seed-laudo-data.js`.

**Validação real**
- Executar o seed em banco descartável (`proinsight_laudo_validation`), nunca no banco de desenvolvimento compartilhado.
- Abrir a tela de laudo no frontend, imprimir/salvar em PDF A4 e conferir:
  - 1 ou 2 páginas sem transbordo;
  - legibilidade em monocromático;
  - logo/branding do tenant;
  - tabela de dobras/perímetros;
  - QR/hash de validação.

**Você valida**
- Inspeção visual do PDF/impressão e aprovação do blueprint.
- Sem frontend/engine de PDF implementados neste repositório, este módulo é **documento + seed**, não feature concluída.

**Commit**
- `docs: add A4 assessment report blueprint` e, separadamente, seed somente após execução real aprovada.

---

## 5. Estratégia para arquivos compartilhados

Usar staging por trechos (`git add -p`) para os arquivos abaixo. Cada trecho pertence ao módulo indicado.

| Arquivo | Trechos |
|---|---|
| `AuthController.java` | sessão JWT/refresh/password → M01; onboarding/tenant self-service → M03; CPF/perfil → M04; captcha → M06 |
| `SecurityConfig.java` | filtros/sessão → M01; actuator/headers/error entry point → M02; sys-mgmt → M03; captcha → M06 |
| `GlobalExceptionHandler.java` | handlers gerais/Mongo/406/503 → M02; captcha `428` → M06 |
| `RegistrationService.java` | criação base de tenant/user → M01; convite/membros → M03; CPF/anti-enumeração → M04 |
| `TenantService.java` | CRUD/tenant base → M01; planos/entitlements/quota → M01; convites/membros → M03 |
| `ClienteService.java` | CPF/documento → M04; IMC/tenant/entitlements → M05 |
| `AvaliacaoService.java` | quota/transação/tenant → M05 |
| `E2ETestBase.java` | helpers base → M01; helpers de planos/tenants/convites/avaliações → módulos correspondentes |
| `probe.py` | harness e ajustes de captcha → M06/M08; paginação → M07 |
| `scripts/live-validation/` | harness base e cenário `m01` → M01; cenários seguintes → módulos correspondentes |
| `application*.properties` | captcha → M06; Mongo/backpressure/observabilidade → M02; demais → módulo correspondente |

Se o staging parcial não produzir um recorte compilável, o módulo seguinte será incorporado ao commit anterior. **Não será usado `git checkout --`, `git reset --hard` ou qualquer comando destrutivo durante o processo.**

---

## 6. Procedimento de validação isolada de um módulo

Exemplo para M06:

```powershell
# 1. Stage somente o módulo, por arquivo ou por hunk
git add -p <arquivos-do-modulo>
git status --short

# 2. Isolar temporariamente o restante (não commitado) da working tree
git stash push --keep-index -u -m "validation-remaining-after-M06"

# 3. Confirmar que só o módulo está visível
git status --short
git diff --cached --stat

# 4. Compilar e rodar ITs reais do módulo
./mvnw test-compile
./mvnw test-compile failsafe:integration-test failsafe:verify `
  "-Dit.test=RateLimitSecurityIT,RefreshTokenAndSessionLifecycleE2EIT,RealWorldJourneysE2EIT"

# 5. Subir app e executar probe direcionado
./mvnw spring-boot:run
python scripts/security-probe/probe.py `
  --base http://localhost:8080 --actuator-base http://localhost:8081 `
  --log-file logs/proinsight.log `
  --admin-email $env:PROINSIGHT_ADMIN_EMAIL `
  --admin-password $env:PROINSIGHT_ADMIN_PASSWORD `
  --jwt-secret $env:JWT_SECRET `
  --captcha-token dev-captcha-ok `
  --area FORGOT-RL `
  --json target/validation/M06/probe-forgot.json

# 6. Encerrar app, registrar evidências e obter aprovação do usuário
# 7. Só então:
git commit -m "feat: require captcha after authentication failures"

# 8. Restaurar o restante dos módulos
git stash pop
```

Se o `stash pop` gerar conflito: **parar, listar os conflitos e resolver preservando todos os hunks**, sem descartar alterações. Pedir intervenção do usuário se houver dúvida.

---

## 7. Gate final (após todos os módulos)

Executar em working tree limpa e com todos os commits aprovados:

```powershell
./mvnw clean verify
docker compose -f docker/docker-compose.yml ps
```

Depois:

```powershell
python scripts/security-probe/probe.py `
  --base http://localhost:8080 `
  --actuator-base http://localhost:8081 `
  --log-file logs/proinsight.log `
  --admin-email $env:PROINSIGHT_ADMIN_EMAIL `
  --admin-password $env:PROINSIGHT_ADMIN_PASSWORD `
  --jwt-secret $env:JWT_SECRET `
  --api-key $env:PROINSIGHT_API_KEY `
  --api-key-tenant $env:PROINSIGHT_API_KEY_TENANT `
  --captcha-token dev-captcha-ok `
  --test-rate-limit `
  --json target/validation/final-probe.json
```

Critérios finais:
- `./mvnw clean verify`: `BUILD SUCCESS`;
- probe: `FAIL=0` e nenhum skip inesperado;
- `git status --short`: apenas arquivos intencionalmente não versionados (`application-local.properties`, `logs/`, artefatos);
- revisão do `git log` mostrando um commit por módulo.

---

## 8. Auditoria documental

### 8.1 Arquivos removidos por não representarem o projeto atual

| Arquivo | Motivo |
|---|---|
| `ANTIGRAVITY_DESKTOP_CONTEXT.md` | Handoff de conversa externa, datado, com status e caminhos locais que não pertencem ao repositório. |
| `ANCHORED_SUMMARY.md` | Resumo de sessão antiga; afirma MongoDB standalone sem transações, stack 3.2.4 e decisões já superadas. |
| `docs/ARCHITECTURE.md` | Arquitetura de julho/2026: diz que não há autenticação, Mongo sem transações e `SecurityConfig` só com BCrypt; não descreve tenants, planos, captcha nem paginação. |
| `docs/system-modules.md` | Versão 1.0 de julho/2026 com lockout de 5/15, rate limit 5/min, contagens de teste e endpoints antigos; substituído pelo plano atual. |
| `docs/SPRINT-PLAN.md` | Planejamento histórico de julho, com fases já concluídas e pendências que não correspondem ao estado atual. |
| `docs/saad-roadmap.md` | Roadmap antigo: recuperação de senha, convites e lockout já mudaram; lockout atual não é 5/15. |
| `docs/security-audit.md` | Auditoria histórica com todos os itens resolvidos; contém plano de teste de 429 e detalhes que não representam o contrato atual. |
| `docs/autenticacao-autorizacao.md` | Descreve explicitamente a união de permissões sem `X-Academia-Id` e `/api/auth/login`, comportamentos removidos/incorretos; é um risco de segurança documental. |
| `docs/p1-investigation.local.md` | Backlog local de outubro/2026 com investigações já concluídas, operação Atlas e caminhos externos; não deve ficar no workspace versionável. |

### 8.2 Arquivos mantidos

| Arquivo | Decisão |
|---|---|
| `AGENTS.md` | Mantido e atualizado para Spring Boot 3.5.16 e convenções atuais. |
| `README_ARCHITECTURE.md` | Mantido; visão curta de camadas ainda válida. |
| `docs/technical-debt.md` | Mantido e reduzido às dívidas atuais (#31 cobrança, #32 quota multi-instância, #33 paginação em memória). Itens históricos concluídos foram removidos. |
| `docs/polymorphic-persistence.md` | Mantido; descreve a solução de persistência polimórfica ainda usada. |
| `docs/referencia-protocolos.md` | Mantido; referência científica dos protocolos. |
| `docs/esteira-incremental.md` | Mantido; referência de cálculo ACSM. |
| `docs/blueprint-laudo-a4.md` | Mantido; blueprint de feature futura, não histórico obsoleto. |
| `.agents/skills/socratic-mentor/SKILL.md` | Mantido; instrução de skill do agente, não documentação do produto. |

---

## 9. Formato de aprovação do usuário

Para cada módulo, responder:

```text
APROVADO M06
Evidência: ../target/validation/M06/probe-forgot.json
Observações: 428 sem Retry-After; token dev liberou o login imediatamente.
```

Sem esse registro, o módulo permanece `em validação` e não é commitado.

---

## 10. Registro de execução

Execuções realizadas em 2026-12-09 com backend local (`SPRING_PROFILES_ACTIVE=local`,
captcha em modo dev) e MongoDB via Docker. Evidências descartáveis em
`target/validation/Mxx/`.

| Módulo | ITs | Probe | Manual | Estado |
|---|---|---|---|---|
| M02 | 16 testes, 0 falhas | 3 PASS | Mongo down/up, 406 e headers OK | validado |
| M03 | 32 testes, 0 falhas | 13 PASS | fluxo coberto pelo probe; bug de header no script manual | validado |
| M04 | 51 testes, 0 falhas | 20 PASS + `T3-05` PASS | 0 `FALHOU` | validação técnica concluída; aceite formal pendente |

Comandos M04:

```powershell
./mvnw test-compile failsafe:integration-test failsafe:verify `
  "-Dit.test=MandatoryCpfModelingE2EIT,InputValidationSecurityIT,AuthIntegrationIT,OnboardingAndInviteIT"

python scripts/security-probe/probe.py `
  --base http://localhost:8080 --actuator-base http://localhost:8081 `
  --log-file logs/proinsight.log `
  --admin-email $env:PROINSIGHT_ADMIN_EMAIL `
  --admin-password $env:PROINSIGHT_ADMIN_PASSWORD `
  --jwt-secret $env:JWT_SECRET `
  --captcha-token dev-captcha-ok `
  --id B1 --id B2 --id B3 --id B4 --id B5 --id B6 --id B7 --id B8 --id B9 `
  --id B10 --id B11 --id B12 --id B13 --id B14 --id B15 `
  --id E2 --id E3 --id E4 --id E5 --id E6 `
  --json target/validation/M04/probe.json
```

Cobertura manual M04: CPF obrigatório (sem CPF, vazio, repetido, DV inválido),
normalização formatado/sem máscara, duplicidade global `409`, anti-enumeração
(`409` e mensagem genérica idêntica para e-mail/userName/CPF) e CNPJ inválido em
onboarding, `POST /academias` e `PUT /auth/me/academia`. O escopo de cliente por
academia versus CPF global foi coberto pelo probe `T3-05`
(`201/409/201/409`).

---

## 11. Execução completa M00-M09 (2026-12-09)

Gate base em working tree limpa:

```text
./mvnw clean verify
BUILD SUCCESS
521 unitários, 0 falhas
244 ITs/E2EITs, 0 falhas
```

Probe full (M08), com API key temporária válida para fechar `A17`:

```text
python scripts/security-probe/probe.py ... --api-key ... --api-key-tenant ... --test-rate-limit
TOTAL=97  PASS=97  FAIL=0  SKIP=0
A17=API-KEY PASS
```

| Módulo | Evidência executada | Resultado |
|---|---|---|
| M00 | Links internos de `AGENTS.md`; `git diff --check` | OK; nenhum link ausente |
| M01 | `scripts/live-validation/run_validation.py --scenario m01`; ITs; probe `AUTHN-401/REFRESH/DEACTIVATE/TENANT-DEACT/PERSONAL-ACAD/ORACULO/ISOLAMENTO` | 62 PASS, 0 FAIL, 1 WARN (compra sem gateway, dívida #31) |
| M02 | `MongoPropertiesBindingIT`, `SecurityHeadersIT`, `UnauthenticatedAndAuthEntryE2EIT`; probe `A7/A16/E26`; manual Mongo down/up, 406 e headers | 16 ITs; 3 PASS; manual OK |
| M03 | `OnboardingAndInviteIT`, `TenantAcademiaUnificationE2EIT`, `RealWorldJourneysE2EIT`, `AuthorizationSecurityIT`; probe `E18-E21/E23-E24/F1-F7/T4-J1/T4-J2` | 32 ITs; 13 PASS; `T4-J3` não existe no probe atual (item obsoleto do plano) |
| M04 | 4 ITs M04; probe `B1-B15/E2-E6`; `T3-05`; manual dos 5 itens | 51 ITs; 21 PASS; 0 falhas manuais |
| M05 | 9 ITs de clientes/avaliações/rollback; probe `E1-E8/E25-E27/T4-J1/T4-J2` | 30 ITs; 12 PASS; jornadas e rollback cobertos |
| M06 | `RateLimitSecurityIT`, `RefreshTokenAndSessionLifecycleE2EIT`, `RealWorldJourneysE2EIT`, `AuthIntegrationIT`; probe `I1/C12`; manual 10 falhas → 428 | 53 ITs; 2 PASS; manual OK (428 sem `Retry-After`, token dev 200/401) |
| M07 | ITs de listagem; `scripts/validation/pagination_smoke.py` | 47 ITs; 29 PASS no smoke (3 páginas, `totalElements` estável, sem duplicatas, cursor inválido 400, header forjado 403) |
| M08 | Probe full; 244 ITs/E2EITs | 97 PASS, 0 FAIL, 0 SKIP; nenhum teste desativado |
| M09 | Seed em `proinsight_laudo_validation`; inspeção do blueprint | 6 clientes, 24 avaliações, 2 protocolos; blueprint contém A4, monocromia, branding, dobras, QR/hash. Inspeção visual do PDF pendente: não há frontend/engine de PDF neste repositório |

Observações:

- A API key usada no `A17` foi criada só para a execução e removida do MongoDB
  ao final; o banco descartável do M09 também foi removido.
- `T4-J3` citado na seção M03 não existe em `scripts/security-probe/probe.py`;
  a cobertura equivalente é `T4-J1`/`T4-J2` + `T3-03`.
- O frontend e a engine de PDF do laudo A4 não estão neste repositório; M09
  permanece documento + seed, conforme a própria seção do módulo.
- O aceite formal por módulo (`APROVADO Mxx`) continua sendo o registro do
  usuário; esta seção registra a validação técnica executada.
