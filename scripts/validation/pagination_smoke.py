#!/usr/bin/env python3
"""M07 cursor pagination smoke test.

Creates an isolated ACADEMIA tenant, inserts N clients through the public API,
then walks `/api/v1/clientes` using only `nextCursor`. Validates contract,
no duplicates/omissions, limit clamp, invalid cursor and tenant isolation.
"""
from __future__ import annotations

import argparse
import json
import random
import string
import sys
import urllib.error
import urllib.request
from pathlib import Path


def rand_digits(n: int) -> str:
    return "".join(random.choice(string.digits) for _ in range(n))


def cpf_valid() -> str:
    digits = [random.randint(0, 9) for _ in range(9)]
    s = sum(d * (10 - i) for i, d in enumerate(digits))
    dv1 = 0 if s % 11 < 2 else 11 - (s % 11)
    digits.append(dv1)
    s = sum(d * (11 - i) for i, d in enumerate(digits))
    dv2 = 0 if s % 11 < 2 else 11 - (s % 11)
    digits.append(dv2)
    return "".join(map(str, digits))


def cnpj_valid() -> str:
    digits = [random.randint(0, 9) for _ in range(8)] + [0, 0, 0, 1]
    w1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]
    s = sum(d * w for d, w in zip(digits, w1))
    dv1 = 0 if s % 11 < 2 else 11 - (s % 11)
    digits.append(dv1)
    w2 = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]
    s = sum(d * w for d, w in zip(digits, w2))
    dv2 = 0 if s % 11 < 2 else 11 - (s % 11)
    digits.append(dv2)
    return "".join(map(str, digits))


class Api:
    def __init__(self, base: str, captcha: str | None):
        self.base = base.rstrip("/")
        self.captcha = captcha

    def request(self, method: str, path: str, body=None, token=None, tenant=None):
        headers = {"Accept": "application/json"}
        data = None
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
        if token:
            headers["Authorization"] = f"Bearer {token}"
        if tenant:
            headers["X-Academia-Id"] = tenant
        if self.captcha:
            headers["X-Captcha-Token"] = self.captcha
        req = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=20) as resp:
                raw = resp.read()
                return resp.status, dict(resp.headers), json.loads(raw) if raw else None
        except urllib.error.HTTPError as exc:
            raw = exc.read()
            try:
                parsed = json.loads(raw) if raw else None
            except json.JSONDecodeError:
                parsed = raw.decode(errors="replace")
            return exc.code, dict(exc.headers), parsed


def check(report: list[dict], name: str, ok: bool, detail: str) -> None:
    report.append({"check": name, "status": "PASS" if ok else "FAIL", "detail": detail})
    print(f"[{'PASS' if ok else 'FAIL'}] {name}: {detail}")
    if not ok:
        raise AssertionError(name)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--captcha-token", default="dev-captcha-ok")
    parser.add_argument("--clients", type=int, default=5)
    parser.add_argument("--page-size", type=int, default=2)
    parser.add_argument("--report", default="target/validation/M07/pagination.json")
    args = parser.parse_args()

    api = Api(args.base, args.captcha_token)
    tag = "".join(random.choice(string.ascii_lowercase + string.digits) for _ in range(10))
    report: list[dict] = []

    status, _, _ = api.request("GET", "/api/v1/plans?size=1")
    check(report, "catalog-public", status == 200, f"GET /plans -> {status}")

    reg = {
        "email": f"m07_{tag}@probe.test",
        "password": "Str0ng!Pass9",
        "userName": f"m07_{tag}",
        "cpf": cpf_valid(),
        "tenantType": "ACADEMIA",
        "tenantName": f"Pagination {tag}",
        "documentNumber": cnpj_valid(),
        "razaoSocial": f"Pagination {tag} LTDA",
    }
    status, _, body = api.request("POST", "/api/v1/auth/register", reg)
    check(report, "tenant-created", status in (200, 201), f"register -> {status}")
    token = body.get("token")
    check(report, "token-issued", bool(token), "register returned access token")
    tenants = list((body.get("academiaPermissoes") or {}).keys())
    if not tenants:
        tenants = body.get("tenantIds") or []
    tenant = tenants[0]
    status, _, me = api.request("GET", "/api/v1/auth/me", token=token, tenant=tenant)
    check(report, "me", status == 200, f"/auth/me -> {status}")
    user_id = me.get("userId") or me.get("id")
    check(report, "user-id", bool(user_id), f"user id={user_id}")

    created_ids = []
    for i in range(args.clients):
        payload = {
            "fullName": f"Pagination Client {i}",
            "email": f"m07_{tag}_{i}@probe.test",
            "phone": "11999990000",
            "cpf": cpf_valid(),
            "dataNascimento": "1990-01-01",
            "sexo": "MASCULINO",
            "academiaId": tenant,
            "avaliadorId": user_id,
        }
        status, _, body = api.request("POST", "/api/v1/clientes", payload, token, tenant)
        if status not in (200, 201):
            check(report, f"client-created-{i}", False, f"POST /clientes -> {status}: {body}")
        created_ids.append(body.get("id"))
    check(report, "clients-created", len(created_ids) == args.clients, f"created={len(created_ids)}")

    # Walk pages using only nextCursor.
    seen: list[str] = []
    cursor = None
    page = 0
    has_more_history = []
    while True:
        path = f"/api/v1/clientes?size={args.page_size}"
        if cursor:
            path += f"&cursor={cursor}"
        status, headers, body = api.request("GET", path, token=token, tenant=tenant)
        check(report, f"page-{page}-status", status == 200, f"GET {path} -> {status}")
        check(
            report,
            f"page-{page}-contract",
            set(body) >= {"content", "nextCursor", "hasMore", "totalElements"},
            f"keys={sorted(body)}",
        )
        content = body["content"]
        check(report, f"page-{page}-limit", len(content) <= args.page_size, f"items={len(content)}")
        check(
            report,
            f"page-{page}-total",
            body.get("totalElements") == args.clients,
            f"totalElements={body.get('totalElements')} expected={args.clients}",
        )
        seen.extend(item["id"] for item in content)
        has_more_history.append(bool(body["hasMore"]))
        if body["hasMore"]:
            check(report, f"page-{page}-cursor", bool(body["nextCursor"]), "hasMore=true has nextCursor")
            cursor = body["nextCursor"]
            page += 1
        else:
            check(report, f"page-{page}-last", body["nextCursor"] is None, "hasMore=false and no nextCursor")
            break
        if page > 100:
            check(report, "page-guard", False, "loop guard exceeded")
    check(report, "multi-page", page >= 1, f"pages={page + 1}")
    check(report, "no-duplicates", len(seen) == len(set(seen)), f"seen={len(seen)} unique={len(set(seen))}")
    check(report, "all-created", set(created_ids).issubset(set(seen)), f"created={len(created_ids)} seen={len(seen)}")

    status, _, body = api.request("GET", "/api/v1/clientes?size=0", token=token, tenant=tenant)
    check(report, "min-clamp", status == 200 and len(body["content"]) == 1, f"size=0 -> status={status}, items={len(body.get('content', []))}")
    status, _, body = api.request("GET", "/api/v1/clientes?size=1000", token=token, tenant=tenant)
    check(report, "max-clamp", status == 200 and len(body["content"]) <= 100, f"size=1000 -> status={status}, items={len(body.get('content', []))}")

    status, headers, body = api.request("GET", "/api/v1/clientes?cursor=not-a-valid-cursor", token=token, tenant=tenant)
    ctype = headers.get("Content-Type", "")
    check(
        report,
        "invalid-cursor",
        status == 400 and "application/problem+json" in ctype,
        f"invalid cursor -> {status} {ctype}",
    )

    status, _, _ = api.request("GET", "/api/v1/clientes/por-academia/foreign-tenant-id", token=token, tenant=tenant)
    check(report, "foreign-tenant-path", status in (403, 404), f"foreign tenant path -> {status}")
    status, _, _ = api.request("GET", "/api/v1/clientes", token=token, tenant="foreign-tenant-id")
    check(report, "forged-header", status in (403, 404), f"forged X-Academia-Id -> {status}")

    # Histórico de avaliações pagina no MongoDB (count + skip/limit + projection).
    status, _, body = api.request(
        "GET", f"/api/v1/clientes/{created_ids[0]}/avaliacoes?size=1", token=token, tenant=tenant)
    check(report, "history-status", status == 200, f"GET /clientes/{{id}}/avaliacoes -> {status}")
    check(
        report,
        "history-contract",
        set(body) >= {"content", "nextCursor", "hasMore", "totalElements"},
        f"keys={sorted(body)}",
    )
    check(
        report,
        "history-empty",
        body.get("content") == [] and body.get("hasMore") is False
        and body.get("nextCursor") is None and body.get("totalElements") == 0,
        f"content={len(body.get('content', []))} hasMore={body.get('hasMore')} "
        f"total={body.get('totalElements')}",
    )
    status, headers, _ = api.request(
        "GET", f"/api/v1/clientes/{created_ids[0]}/avaliacoes?cursor=not-a-valid-cursor",
        token=token, tenant=tenant)
    ctype = headers.get("Content-Type", "")
    check(
        report,
        "history-invalid-cursor",
        status == 400 and "application/problem+json" in ctype,
        f"invalid cursor -> {status} {ctype}",
    )

    out = Path(args.report)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    failed = [item for item in report if item["status"] == "FAIL"]
    print(f"TOTAL={len(report)} PASS={len(report) - len(failed)} FAIL={len(failed)}")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
