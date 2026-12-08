# Validacao live reutilizavel

Base black-box para validar o ProInsight com HTTP real, sem mocks e sem acesso
direto ao banco. Cada modulo funcional adiciona um cenario em `scenarios/` e
reutiliza o cliente, atores, geradores de CPF/CNPJ, checks e relatorio JSON do
`lv_harness.py`.

## Por que existe

- Os testes `*IT`/`*E2EIT` continuam sendo o gate automatizado do Maven.
- Este harness simula jornadas de usuarios e de SaaS contra a aplicacao real,
  incluindo efeitos colaterais em MongoDB, rate limit, JWT e isolamento.
- O mesmo relatorio e os mesmos atores podem ser usados nas validacoes manuais
  de M01 a M09.

## Pre-requisitos

```powershell
docker compose -f docker/docker-compose.yml up -d
$env:SPRING_PROFILES_ACTIVE = "local"
./mvnw spring-boot:run
```

Use sempre um banco descartavel ou o banco local de desenvolvimento. O cenario
cria usuarios e tenants reais com e-mails unicos.

## Comandos

M01 completo:

```powershell
$env:PROINSIGHT_ADMIN_EMAIL = "admin@proinsight.com"
$env:PROINSIGHT_ADMIN_PASSWORD = "<senha-local>"
$env:PROINSIGHT_CAPTCHA_TOKEN = "dev-captcha-ok"

python scripts/live-validation/run_validation.py `
  --scenario m01 `
  --base http://localhost:8080 `
  --report target/validation/M01/live.json
```

Sem admin, os checks de desativacao de conta ficam `SKIP`:

```powershell
python scripts/live-validation/run_validation.py --scenario m01
```

O exit code e `0` apenas quando nao ha `FAIL`. `WARN` e `SKIP` nao derrubam a
execucao, mas aparecem no relatorio e no resumo do terminal.

Alem de `live.json`, cada execucao grava `actors.json` no mesmo diretorio com
e-mail, senha vigente, CPF e tenants dos atores criados. Use esse arquivo para a
validacao manual; ele fica em `target/` e nao deve ser versionado nem compartilhado.

## Cenarios

| ID | Cenario | Cobertura |
|---|---|---|
| `m01` | Fundacao SaaS | catalogo de planos/precos, registro de academia e personal, trial/entitlements, sessao, refresh rotation, logout, troca de senha, desativacao, isolamento entre tenants, compra de plano |

## O que voce deve validar manualmente no M01

1. Abrir o app com os atores de `target/validation/M01/actors.json` e confirmar
   que o painel da academia e o painel do personal mostram os dados reais criados
   pelo script.
2. Fazer login em duas abas; trocar a senha em uma e confirmar que a outra aba
   perde a sessao no proximo request.
3. Tentar abrir o tenant B estando autenticado como tenant A, inclusive forjando
   `X-Academia-Id`; deve retornar `403`/`404` sem vazar dados.
4. Conferir no catalogo que `personal_starter` nao aparece para academia e que
   `academia_pro` nao pode ser aplicado a personal.
5. Confirmar o comportamento de compra sem pagamento: hoje o script registra
   `WARN` e a divida #31; a decisao de produto continua pendente.

## Problemas conhecidos que o M01 pode revelar

- **Compra sem cobranca:** `purchase-plan` ativa entitlements sem gateway
  (divida #31). O script nao esconde isso; gera `WARN`.
- **Replay de refresh:** a reutilizacao de um refresh revogado derruba todas as
  sessoes do usuario. E uma resposta de seguranca, mas deve ser validada como
  comportamento de produto.
- **Acoplamento de commit:** os controllers de tenant/planos ja usam
  `PageResponse` e `PaginationSupport`; o recorte de M01 precisara incluir a
  base de paginacao para compilar. O mesmo vale para o captcha em `AuthController`
  e `SecurityConfig`. Esses acoplamentos devem ser tratados no staging, nao
  ignorados.
