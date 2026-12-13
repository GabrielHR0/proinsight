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

- **Status:** Mitigado nos históricos não limitados
- **Problema:** Parte dos endpoints migrados para `PageResponse` (planos, preços, tenants, convites, protocolos, tabelas e vínculos por dono) ainda carrega a lista completa do repositório e fatia em memória via `PaginationSupport.page`.
- **Mitigação:** Clientes, usuários globais (`/admin/users`) e histórico de avaliações por cliente agora paginam no MongoDB (`Pageable`/`skip`+`limit` + `count`) e usam `PaginationSupport.fromSpringPage`/contrato único. O histórico usa cursor opaco (`CursorCodec`) e desempate por `_id` para ordenação estável.
- **Impacto remanescente:** As listas em memória restantes são catálogos pequenos (planos, preços, protocolos, tabelas) ou limitadas pelo plano/vínculo (tenants por dono, membros, convites), então o custo é desprezível.
- **Próximo passo:** Se algum catálogo crescer, expor `Pageable` nos repositórios correspondentes e reutilizar o mesmo contrato. Migrar para keyset real (`createdAt` + `_id`) caso o volume de históricos justifique evitar `skip` profundo.
