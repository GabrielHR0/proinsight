# Technical Debt — Proinsight

> Atualizado: 2026-12-07
>
> Escopo: dívidas ainda presentes no código atual. Itens históricos já resolvidos foram removidos.

---

## 31. Compra de plano sem cobrança

- **Status:** Pendente (decisão de produto)
- **Problema:** `POST /tenants/{id}/purchase` e fluxos equivalentes ativam plano e entitlements sem gateway de pagamento. Qualquer admin do tenant consegue adquirir plano sem cobrança.
- **Decisão:** Manter documentado até a implementação de billing.
- **Próximo passo:** Introduzir `PaymentGateway` (Strategy) e um estado `PENDING_PAYMENT` antes de aplicar `EntitlementSource.PLAN`.

## 32. Consumo de quota não atômico entre instâncias

- **Status:** Mitigado parcialmente
- **Problema:** `TenantService.checkAndConsumeQuota` faz read-modify-write.
- **Mitigação:** Lock por tenant com Caffeine (`weakValues`) serializa a operação dentro da JVM.
- **Pendente:** Contador atômico no MongoDB (`findAndModify` + `$inc` condicional ao limite) para múltiplas instâncias.

## 33. Paginação de listagens em memória

- **Status:** Pendente
- **Problema:** Os endpoints migrados para `PageResponse` (clientes, avaliações, planos, preços, tenants, convites, protocolos, tabelas) carregam a lista completa do repositório e fatiam em memória via `PaginationSupport.page`.
- **Impacto:** Memória e latência crescem com o volume do tenant; aceitável para catálogos pequenos e limitados, mas não para históricos grandes.
- **Próximo passo:** Expor `Pageable`/keyset nos repositórios e usar `PaginationSupport.fromSpringPage`. O contrato (`content`, `nextCursor`, `hasMore`, `totalElements`) já suporta essa troca sem quebrar clientes.
