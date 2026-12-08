"""
M01 - Fundacao SaaS: identidade, sessao, tenant, planos e isolamento.

This scenario is deliberately black-box and uses only HTTP. It creates real
accounts and organizations each run, so it can be executed repeatedly against
the local profile without relying on pre-existing fixtures.
"""
from __future__ import annotations

import time
from typing import Any

from lv_harness import (
    Actor,
    LiveApi,
    Response,
    ValidationContext,
    entitlement,
    find_item,
    read_page_content,
    redact,
)


AREA_CATALOG = "M01-SAAS"
AREA_ONBOARD = "M01-ONBOARD"
AREA_TENANT = "M01-TENANT"
AREA_SESSION = "M01-SESSION"
AREA_ISOLATION = "M01-ISOLATION"


def run(ctx: ValidationContext, *, admin_identity: str | None = None,
        admin_password: str | None = None) -> None:
    api = ctx.api
    public_plan_catalog(ctx, api)
    academy = onboard_academy(ctx, api)
    personal = onboard_personal(ctx, api)
    ctx.manual_actor("academy", academy)
    ctx.manual_actor("personal", personal)

    if academy.tenant_id:
        tenant_contract(ctx, api, academy)
        session_contract(ctx, api, academy)
        if admin_identity and admin_password:
            account_deactivation(ctx, api, academy, admin_identity, admin_password)
        purchase_contract(ctx, api, academy)
    else:
        for check_id in ("M01-TENANT-01", "M01-SESSION-01", "M01-SAAS-05"):
            ctx.skip(check_id, AREA_TENANT, "Depende de tenant de academia", "registro de academia falhou")

    if academy.tenant_id and personal.tenant_id:
        isolation_contract(ctx, api, academy, personal)
    else:
        ctx.skip("M01-ISOLATION-01", AREA_ISOLATION, "Depende de dois tenants",
                 "um dos registros falhou")

    # Always attempt to leave a successful purchase state as evidence, but do
    # not mask a previous failure in the catalog/onboarding steps.
    if not any(result["status"] == "FAIL" for result in ctx.results):
        ctx.pass_("M01-SCENARIO", "M01", "Fluxo real de academia, personal e SaaS concluido",
                  "ver relatorio para detalhes")


def public_plan_catalog(ctx: ValidationContext, api: LiveApi) -> None:
    plans_response = api.plans()
    ctx.expect_status("M01-SAAS-01", AREA_CATALOG,
                      "Catalogo de planos e publico e responde 200", plans_response, 200)
    plans = read_page_content(plans_response)
    ctx.check("M01-SAAS-02", AREA_CATALOG,
              "Catalogo contem beta, academia_pro e personal_starter",
              all(find_item(plans, "id", key) for key in
                  ("beta", "academia_pro", "personal_starter")),
              f"planos={[item.get('id') for item in plans]}")

    prices_response = api.prices_for_plan("academia_pro")
    ctx.expect_status("M01-SAAS-03", AREA_CATALOG,
                      "Precos de academia_pro sao publicos", prices_response, 200)
    prices = read_page_content(prices_response)
    ctx.check("M01-SAAS-04", AREA_CATALOG,
              "Preco mensal de academia_pro existe no catalogo",
              any(item.get("id") == "price_academia_pro_mensal" for item in prices),
              f"precos={[item.get('id') for item in prices]}")

    calculation = api.calculate_price("price_personal_pro_mensal", "PRO2026")
    ctx.expect_status("M01-SAAS-06", AREA_CATALOG,
                      "Calculo publico de preco com cupom responde 200", calculation, 200)
    ctx.expect_json("M01-SAAS-07", AREA_CATALOG,
                    "Cupom reduz o preco final do Personal Pro",
                    calculation,
                    lambda body: int(body.get("finalPriceCents") or 0) < int(body.get("basePriceCents") or 0),
                    "esperado final < base")


def onboard_academy(ctx: ValidationContext, api: LiveApi) -> Actor:
    response, actor = api.register_academy()
    ctx.expect_status("M01-ONBOARD-01", AREA_ONBOARD,
                      "Registro real de academia retorna 201", response, 201)
    ctx.check("M01-ONBOARD-02", AREA_ONBOARD,
              "Registro emite access e refresh token",
              bool(actor.access and actor.refresh),
              f"access={bool(actor.access)} refresh={bool(actor.refresh)}")
    ctx.check("M01-ONBOARD-03", AREA_ONBOARD,
              "Registro de academia cria tenant vinculado ao owner",
              bool(actor.tenant_id),
              f"tenantIds={actor.tenant_ids}")

    if actor.tenant_id:
        me = api.me(actor)
        ctx.expect_status("M01-ONBOARD-04", AREA_ONBOARD,
                          "Token emitido no registro acessa /auth/me", me, 200)
        ctx.expect_json("M01-ONBOARD-05", AREA_ONBOARD,
                        "Owner ve o tenant recem-criado nas suas permissoes",
                        me,
                        lambda body: actor.tenant_id in (body.get("academiaIds") or []),
                        f"tenant={actor.tenant_id}")
        tenants = api.my_tenants(actor)
        ctx.expect_status("M01-ONBOARD-06", AREA_ONBOARD,
                          "Owner lista seus tenants", tenants, 200)
        content = read_page_content(tenants)
        ctx.check("M01-ONBOARD-07", AREA_ONBOARD,
                  "Tenant recem-criado aparece em /tenants/my",
                  any(item.get("id") == actor.tenant_id for item in content),
                  f"tenant={actor.tenant_id}")
        ctx.expect_json("M01-ONBOARD-08", AREA_ONBOARD,
                        "Listagem usa contrato PageResponse com content",
                        tenants,
                        lambda body: isinstance(body.get("content"), list) and "page" not in body,
                        "sem campo page")
    else:
        for check_id in ("M01-ONBOARD-04", "M01-ONBOARD-05",
                         "M01-ONBOARD-06", "M01-ONBOARD-07", "M01-ONBOARD-08"):
            ctx.skip(check_id, AREA_ONBOARD, "Fluxo de academia", "tenant nao retornado")
    return actor


def onboard_personal(ctx: ValidationContext, api: LiveApi) -> Actor:
    response, actor = api.register_personal()
    ctx.expect_status("M01-ONBOARD-09", AREA_ONBOARD,
                      "Registro real de personal autonomo retorna 201", response, 201)
    ctx.check("M01-ONBOARD-10", AREA_ONBOARD,
              "Personal recebe tenant e tokens",
              bool(actor.tenant_id and actor.access and actor.refresh),
              f"tenantIds={actor.tenant_ids}")
    if actor.tenant_id:
        tenant = api.get_tenant(actor, actor.tenant_id, header=actor.tenant_id)
        ctx.expect_status("M01-ONBOARD-11", AREA_ONBOARD,
                          "Personal consulta o proprio tenant", tenant, 200)
        ctx.expect_json("M01-ONBOARD-12", AREA_ONBOARD,
                        "Tenant do personal tem tipo PERSONAL_AUTONOMO",
                        tenant, lambda body: body.get("type") == "PERSONAL_AUTONOMO")
        ctx.expect_json("M01-ONBOARD-13", AREA_ONBOARD,
                        "Trial inicial de personal limita seats a 1",
                        tenant,
                        lambda body: (entitlement(body, "seats") or {}).get("limitValue") == 1,
                        "seats esperado=1")
    else:
        for check_id in ("M01-ONBOARD-11", "M01-ONBOARD-12", "M01-ONBOARD-13"):
            ctx.skip(check_id, AREA_ONBOARD, "Fluxo de personal", "tenant nao retornado")
    return actor


def tenant_contract(ctx: ValidationContext, api: LiveApi, actor: Actor) -> None:
    response = api.get_tenant(actor, actor.tenant_id, header=actor.tenant_id)
    ctx.expect_status("M01-TENANT-01", AREA_TENANT,
                      "Owner acessa o proprio tenant", response, 200)
    ctx.expect_json("M01-TENANT-02", AREA_TENANT,
                    "Tenant nasce como ACADEMIA ativo no plano beta",
                    response,
                    lambda body: body.get("type") == "ACADEMIA"
                    and body.get("active") is True
                    and body.get("activePlanKey") == "beta")
    ctx.expect_json("M01-TENANT-03", AREA_TENANT,
                    "Trial de academia inclui 5 seats e source TRIAL",
                    response,
                    lambda body: (entitlement(body, "seats") or {}).get("limitValue") == 5
                    and (entitlement(body, "seats") or {}).get("source") == "TRIAL")
    ctx.expect_json("M01-TENANT-04", AREA_TENANT,
                    "Tenant nao expoe campos internos de senha ou token",
                    response,
                    lambda body: not any(key in body for key in
                                         ("password", "token", "refreshToken", "jwt")))

    missing_header = api.http.request(
        "GET", "/api/v1/auth/me/tenant", token=actor.access,
    )
    ctx.expect_status("M01-TENANT-05", AREA_TENANT,
                      "Endpoint ativo exige X-Academia-Id", missing_header, [400, 403])

    me_tenant = api.me_tenant(actor)
    ctx.expect_status("M01-TENANT-06", AREA_TENANT,
                      "Owner consulta o tenant ativo pelo header", me_tenant, 200)
    ctx.expect_json("M01-TENANT-07", AREA_TENANT,
                    "Tenant ativo coincide com o tenant do registro",
                    me_tenant, lambda body: body.get("id") == actor.tenant_id)

    new_name = f"Academia Editada {int(time.time())}"
    update = api.update_my_tenant(actor, {"name": new_name})
    ctx.expect_status("M01-TENANT-08", AREA_TENANT,
                      "Owner atualiza dados basicos do proprio tenant", update, 200)
    ctx.expect_json("M01-TENANT-09", AREA_TENANT,
                    "Atualizacao persiste o novo nome",
                    update, lambda body: body.get("name") == new_name)

    no_auth = api.http.request("GET", "/api/v1/tenants/my")
    ctx.expect_status("M01-TENANT-10", AREA_TENANT,
                      "Listagem de tenants nao e publica", no_auth, 401)

    # A valid token with a malformed tenant header must not fall back silently
    # to another tenant or to a global context.
    forged = api.http.request(
        "GET", "/api/v1/auth/me/tenant", token=actor.access,
        tenant="000000000000000000000000",
    )
    ctx.expect_status("M01-TENANT-11", AREA_TENANT,
                      "Header X-Academia-Id forjado nao vira contexto global", forged, 403)


def session_contract(ctx: ValidationContext, api: LiveApi, actor: Actor) -> None:
    login_response = api.login(actor.email, actor.password)
    ctx.expect_status("M01-SESSION-01", AREA_SESSION,
                      "Login real por e-mail retorna 200", login_response, 200)
    if login_response.status != 200:
        return
    session = Actor.from_login(
        login_response.json(), email=actor.email, username=actor.username,
        password=actor.password, cpf=actor.cpf,
    )
    ctx.check("M01-SESSION-02", AREA_SESSION,
              "Login retorna access e refresh",
              bool(session.access and session.refresh))

    first_me = api.me(session)
    ctx.expect_status("M01-SESSION-03", AREA_SESSION,
                      "Access token de login acessa /auth/me", first_me, 200)

    refresh_response = api.refresh(session)
    ctx.expect_status("M01-SESSION-04", AREA_SESSION,
                      "Refresh valido retorna novo par de tokens", refresh_response, 200)
    if refresh_response.status == 200:
        rotated = session.rotated(refresh_response.json())
        ctx.check("M01-SESSION-05", AREA_SESSION,
                  "Refresh rotaciona o token",
                  bool(rotated.refresh) and rotated.refresh != session.refresh)
        rotated_me = api.me(rotated)
        ctx.expect_status("M01-SESSION-06", AREA_SESSION,
                          "Novo access token funciona antes de replay", rotated_me, 200)

        replay = api.refresh(session)
        ctx.expect_status("M01-SESSION-07", AREA_SESSION,
                          "Reutilizar refresh antigo e rejeitado", replay, 401)
        # Replay of a revoked token is treated as theft: the implementation
        # revokes all sessions and invalidates tokens emitted before it. This
        # is a valid hardening behavior, but it must not return 200.
        after_replay = api.me(rotated)
        ctx.check("M01-SESSION-08", AREA_SESSION,
                  "Replay de refresh nao deixa sessao roubada ativa",
                  after_replay.status in (401, 403),
                  f"status={after_replay.status}")
    else:
        for check_id in ("M01-SESSION-05", "M01-SESSION-06",
                         "M01-SESSION-07", "M01-SESSION-08"):
            ctx.skip(check_id, AREA_SESSION, "Rotacao de refresh", "refresh inicial falhou")

    # A fresh session avoids side effects from replay detection.
    fresh_login = api.login(actor.email, actor.password)
    if fresh_login.status != 200:
        ctx.fail("M01-SESSION-09", AREA_SESSION,
                 "Re-login apos replay de refresh", f"status={fresh_login.status}")
        return
    fresh = session.rotated(fresh_login.json())
    ctx.expect_status("M01-SESSION-09", AREA_SESSION,
                      "Usuario consegue abrir nova sessao apos replay", fresh_login, 200)

    logout = api.logout(fresh)
    ctx.expect_status("M01-SESSION-10", AREA_SESSION,
                      "Logout responde 204", logout, 204)
    after_logout = api.me(fresh)
    ctx.expect_status("M01-SESSION-11", AREA_SESSION,
                      "Access token nao funciona apos logout", after_logout, 401)
    after_logout_refresh = api.refresh(fresh)
    ctx.expect_status("M01-SESSION-12", AREA_SESSION,
                      "Refresh token nao funciona apos logout", after_logout_refresh, 401)

    tampered = fresh.access[:-1] + ("a" if fresh.access[-1] != "a" else "b")
    tampered_response = api.http.request(
        "GET", "/api/v1/auth/me", token=tampered,
    )
    ctx.expect_status("M01-SESSION-13", AREA_SESSION,
                      "JWT adulterado continua 401", tampered_response, 401)

    access_as_refresh = api.http.request(
        "POST", "/api/v1/auth/refresh",
        json_body={"refreshToken": fresh.access},
    )
    ctx.expect_status("M01-SESSION-14", AREA_SESSION,
                      "Access token nao e aceito como refresh", access_as_refresh, 401)

    # Two independent sessions; changing the password must revoke both.
    first = api.login(actor.email, actor.password)
    second = api.login(actor.email, actor.password)
    if first.status != 200 or second.status != 200:
        ctx.skip("M01-SESSION-15", AREA_SESSION,
                 "Troca de senha revoga sessoes", "nao foi possivel abrir duas sessoes")
        return
    first_actor = fresh.rotated(first.json())
    second_actor = fresh.rotated(second.json())
    new_password = "Changed@12345"
    changed = api.change_password(first_actor, actor.password, new_password)
    ctx.expect_status("M01-SESSION-15", AREA_SESSION,
                      "Troca de senha autenticada responde 204", changed, 204)
    time.sleep(0.25)
    old_access = api.me(second_actor)
    ctx.expect_status("M01-SESSION-16", AREA_SESSION,
                      "Access token de outra sessao e invalidado", old_access, 401)
    old_refresh = api.refresh(second_actor)
    ctx.expect_status("M01-SESSION-17", AREA_SESSION,
                      "Refresh token de outra sessao e invalidado", old_refresh, 401)
    old_password_login = api.login(actor.email, actor.password)
    ctx.expect_status("M01-SESSION-18", AREA_SESSION,
                      "Senha antiga deixa de autenticar", old_password_login, 401)
    new_password_login = api.login(actor.email, new_password)
    ctx.expect_status("M01-SESSION-19", AREA_SESSION,
                      "Nova senha autentica", new_password_login, 200)
    actor.password = new_password
    if new_password_login.status == 200:
        renewed = Actor.from_login(
            new_password_login.json(), email=actor.email,
            username=actor.username, password=new_password, cpf=actor.cpf,
        )
        # The previous access/refresh pair was intentionally revoked by the
        # password change. Keep the actor usable for the SaaS/isolation steps.
        actor.access = renewed.access
        actor.refresh = renewed.refresh
        actor.user_id = renewed.user_id or actor.user_id


def account_deactivation(ctx: ValidationContext, api: LiveApi, actor: Actor,
                         admin_identity: str, admin_password: str) -> None:
    admin_login = api.login(admin_identity, admin_password)
    if admin_login.status != 200:
        ctx.skip("M01-SESSION-20", AREA_SESSION,
                 "Desativacao pelo administrador", f"login admin status={admin_login.status}")
        return
    admin_body = admin_login.json()
    admin_access = str(admin_body.get("token") or "")
    if not admin_access:
        ctx.skip("M01-SESSION-20", AREA_SESSION,
                 "Desativacao pelo administrador", "admin sem access token")
        return

    victim_login = api.login(actor.email, actor.password)
    if victim_login.status != 200:
        ctx.skip("M01-SESSION-20", AREA_SESSION,
                 "Desativacao pelo administrador", "vitima nao autenticou")
        return
    victim = actor.rotated(victim_login.json())
    victim_id = victim.user_id

    try:
        disabled = api.admin_toggle_active(admin_access, victim_id)
        ctx.expect_status("M01-SESSION-20", AREA_SESSION,
                          "Admin desativa usuario real", disabled, 200)
        disabled_me = api.me(victim)
        ctx.expect_status("M01-SESSION-21", AREA_SESSION,
                          "Usuario desativado perde access token", disabled_me, 401)
        disabled_refresh = api.refresh(victim)
        ctx.expect_status("M01-SESSION-22", AREA_SESSION,
                          "Usuario desativado perde refresh token", disabled_refresh, 401)
    finally:
        # Reactivate even if an assertion above failed. The admin endpoint is
        # idempotent in the sense that it toggles the current state.
        api.admin_toggle_active(admin_access, victim_id)

    reactivated_login = api.login(actor.email, actor.password)
    ctx.expect_status("M01-SESSION-23", AREA_SESSION,
                      "Usuario reativado volta a autenticar", reactivated_login, 200)
    if reactivated_login.status == 200:
        renewed = Actor.from_login(
            reactivated_login.json(), email=actor.email,
            username=actor.username, password=actor.password, cpf=actor.cpf,
        )
        actor.access = renewed.access
        actor.refresh = renewed.refresh
        actor.user_id = renewed.user_id or actor.user_id


def isolation_contract(ctx: ValidationContext, api: LiveApi,
                       academy: Actor, personal: Actor) -> None:
    read_cross = api.get_tenant(academy, personal.tenant_id, header=academy.tenant_id)
    ctx.expect_status("M01-ISOLATION-01", AREA_ISOLATION,
                      "Academia A nao le tenant B pelo path", read_cross, [403, 404])
    update_cross = api.update_tenant(
        academy, personal.tenant_id,
        {"name": "Tentativa de sequestro"},
        header=academy.tenant_id,
    )
    ctx.expect_status("M01-ISOLATION-02", AREA_ISOLATION,
                      "Academia A nao altera tenant B pelo path", update_cross, [403, 404])
    forged_context = api.me_tenant(academy, tenant=personal.tenant_id)
    ctx.expect_status("M01-ISOLATION-03", AREA_ISOLATION,
                      "Academia A nao acessa contexto B via header", forged_context, 403)
    reverse = api.get_tenant(personal, academy.tenant_id, header=personal.tenant_id)
    ctx.expect_status("M01-ISOLATION-04", AREA_ISOLATION,
                      "Personal B nao le tenant A pelo path", reverse, [403, 404])


def purchase_contract(ctx: ValidationContext, api: LiveApi, actor: Actor) -> None:
    # This endpoint currently has no payment gateway (known debt #31). The
    # scenario records the real behavior explicitly instead of hiding it.
    purchase = api.purchase_plan(actor, actor.tenant_id, "academia_pro")
    if purchase.status in (401, 403):
        ctx.fail("M01-SAAS-05", AREA_CATALOG,
                 "Sessao valida para executar a compra",
                 f"status={purchase.status}; verifique invalidacao de token no cenario")
        return
    if purchase.status == 200:
        ctx.warn("M01-SAAS-05", AREA_CATALOG,
                 "Compra de plano sem gateway de pagamento",
                 "plano ativado; divida #31 conhecida")
        ctx.expect_json("M01-SAAS-08", AREA_CATALOG,
                        "Plano comprado aparece ativo no tenant",
                        purchase, lambda body: body.get("activePlanKey") == "academia_pro")
        ctx.expect_json("M01-SAAS-09", AREA_CATALOG,
                        "Entitlements do plano substituem o trial",
                        purchase,
                        lambda body: (entitlement(body, "seats") or {}).get("limitValue") == 10
                        and (entitlement(body, "seats") or {}).get("source") == "PLAN")
    else:
        ctx.pass_("M01-SAAS-05", AREA_CATALOG,
                  "Compra sem pagamento foi bloqueada",
                  f"status={purchase.status}")

    beta = api.purchase_plan(actor, actor.tenant_id, "beta")
    ctx.expect_status("M01-SAAS-10", AREA_CATALOG,
                      "Plano beta nao pode ser comprado", beta, [400, 409, 422])

    # A second, independent actor prevents the failed purchase from changing
    # the original actor's session/tenant expectations.
    mismatch_response, mismatch_actor = api.register_personal("m01-plan-mismatch")
    if mismatch_response.status == 201 and mismatch_actor.tenant_id:
        mismatch = api.purchase_plan(
            mismatch_actor, mismatch_actor.tenant_id, "academia_pro",
        )
        ctx.expect_status("M01-SAAS-11", AREA_CATALOG,
                          "Plano de academia nao e aplicado a personal", mismatch,
                          [400, 409, 422])
    else:
        ctx.skip("M01-SAAS-11", AREA_CATALOG,
                 "Plano de academia nao e aplicado a personal",
                 f"registro auxiliar status={mismatch_response.status}")
