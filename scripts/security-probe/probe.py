"""
Black-box / opaque-box HTTP security probe suite for ProInsight.

Premise: we do NOT rely on internal source code at runtime. We test the public
HTTP surface (/api/v1/* and /actuator/*). Each probe states a hypothesis about
how a hardened system SHOULD behave and records what the system ACTUALLY does.

Usage:
    python probe.py [--base http://localhost:8080] [--actuator-base http://localhost:8081] [--json report.json]

Notes:
    - Under Spring 'local' profile, Actuator runs on port 8081 (use --actuator-base http://localhost:8081).
    - Exit code is 0 iff FAIL count == 0 (SKIP is non-fatal), clamped to [0, 255].
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import json
import os
import random
import re
import string
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from typing import Any


API = "/api/v1"
RESET_TOKEN_RE = re.compile(
    r"Password reset link for ([^:\s]+):\s*\S+\?token=([A-Za-z0-9_\-]+)"
)


class _Resp:
    """Minimal HTTP response wrapper (stdlib only, no third-party dependencies)."""

    def __init__(self, status: int, text: str, headers: dict[str, str], elapsed: float = 0.0, path: str = ""):
        self.status_code = status
        self.text = text
        self.headers = headers or {}
        self.elapsed = elapsed
        self.path = path

    def header(self, name: str, default: str = "") -> str:
        target = name.lower()
        for k, v in self.headers.items():
            if k.lower() == target:
                return v
        return default

    def json(self) -> Any:
        return json.loads(self.text) if self.text else {}


# --------------------------------------------------------------------------- pure helpers

def rnd(n: int = 6) -> str:
    return "".join(random.choices(string.ascii_lowercase + string.digits, k=n))


def cpf_valid() -> str:
    """Generate a valid Brazilian CPF (11 digits, Mod-11)."""
    while True:
        base = [random.randint(0, 9) for _ in range(9)]
        if len(set(base)) > 1:
            break
    for _ in range(2):
        s = sum(d * w for d, w in zip(base, range(len(base) + 1, 1, -1)))
        r = (s * 10) % 11
        base.append(0 if r == 10 else r)
    return "".join(map(str, base))


def fmt_cpf(c: str) -> str:
    return f"{c[:3]}.{c[3:6]}.{c[6:9]}-{c[9:]}"


def cnpj_valid() -> str:
    """Generate a valid Brazilian CNPJ (14 digits, Mod-11)."""
    while True:
        base = [random.randint(0, 9) for _ in range(8)] + [0, 0, 0, 1]
        if len(set(base[:8])) > 1:
            break
    for weights in (
        [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2],
        [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2],
    ):
        s = sum(d * w for d, w in zip(base, weights))
        r = s % 11
        base.append(0 if r < 2 else 11 - r)
    return "".join(map(str, base))


def b64url(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode("ascii")


def _decode_jwt_secret(secret: str) -> bytes:
    cleaned = re.sub(r"\s+", "", secret)
    try:
        padded = cleaned + "=" * (-len(cleaned) % 4)
        decoded = base64.b64decode(padded, validate=True)
        if len(decoded) >= 32:
            return decoded
    except Exception:
        pass
    return secret.encode("utf-8")


def forge_jwt(
    secret: str | None,
    *,
    sub: str = "admin@probe.test",
    user_id: str | None = None,
    exp: int | None = None,
    iat: int | None = None,
    jti: str | None = None,
    include_jti: bool = True,
    iss: str = "proinsight-api",
    aud: str = "proinsight-app",
    academia_ids: list[str] | None = None,
    alg: str | None = None,
) -> str:
    now = int(time.time())
    key_bytes = _decode_jwt_secret(secret) if secret else b"wrong-secret-key-for-invalid-signature-probe-1234567890"
    if alg == "none":
        chosen_alg = "none"
    elif alg:
        chosen_alg = alg
    elif len(key_bytes) >= 64:
        chosen_alg = "HS512"
    elif len(key_bytes) >= 48:
        chosen_alg = "HS384"
    else:
        chosen_alg = "HS256"

    claims: dict[str, Any] = {
        "sub": sub,
        "iss": iss,
        "aud": aud,
        "iat": iat if iat is not None else now,
        "exp": exp if exp is not None else now + 3600,
    }
    if include_jti:
        claims["jti"] = jti or str(uuid.uuid4())
    if user_id is not None:
        claims["userId"] = user_id
    if academia_ids is not None:
        claims["academiaIds"] = academia_ids

    header_b64 = b64url(json.dumps({"alg": chosen_alg, "typ": "JWT"}, separators=(",", ":")).encode("utf-8"))
    payload_b64 = b64url(json.dumps(claims, separators=(",", ":")).encode("utf-8"))
    if chosen_alg == "none":
        return f"{header_b64}.{payload_b64}."

    hash_mod = {
        "HS256": hashlib.sha256,
        "HS384": hashlib.sha384,
        "HS512": hashlib.sha512,
    }[chosen_alg]
    sig = hmac.new(key_bytes, f"{header_b64}.{payload_b64}".encode("ascii"), hash_mod).digest()
    return f"{header_b64}.{payload_b64}.{b64url(sig)}"


def body(r: _Resp) -> Any:
    try:
        return r.json()
    except Exception:
        return {}


def body_dict(r: _Resp) -> dict[str, Any]:
    b = body(r)
    return b if isinstance(b, dict) else {}


def nested_dict(d: Any, key: str) -> dict[str, Any]:
    if isinstance(d, dict):
        v = d.get(key)
        if isinstance(v, dict):
            return v
    return {}


def tokens_of(b: Any) -> tuple[str | None, str | None]:
    if not isinstance(b, dict):
        return None, None
    access = b.get("accessToken") or b.get("token") or b.get("access_token")
    refresh = b.get("refreshToken") or b.get("refresh_token")
    return access, refresh


def extract_reset_token_from_log(log_path: str, email: str) -> str | None:
    if not log_path or not os.path.isfile(log_path):
        return None
    try:
        with open(log_path, "r", encoding="utf-8", errors="replace") as f:
            content = f.read()
    except OSError:
        return None
    found = None
    for m in RESET_TOKEN_RE.finditer(content):
        if m.group(1).strip().lower() == email.strip().lower():
            found = m.group(2).strip()
    return found


# --------------------------------------------------------------------------- HTTP client

class Client:
    def __init__(
        self,
        base: str,
        actuator_base: str | None = None,
        timeout: float = 15.0,
        no_rate_limit_wait: bool = False,
        captcha_token: str | None = None,
    ):
        self.base = base.rstrip("/")
        self.actuator_base = (actuator_base or base).rstrip("/")
        self.timeout = float(timeout)
        self.no_rate_limit_wait = bool(no_rate_limit_wait)
        self.captcha_token = (captcha_token or "").strip() or None
        self.captcha_header = "X-Captcha-Token"
        self.slow: list[tuple[str, str, int, float]] = []
        self.rate_limited: list[tuple[str, str]] = []
        self.captcha_required: list[tuple[str, str]] = []
        self.refresh_window_start: float | None = None
        self.refresh_fail_count: int = 0

    def _parse_retry_wait(self, r: _Resp) -> float:
        for hdr in ("Retry-After", "X-RateLimit-Reset"):
            raw = r.header(hdr)
            if raw:
                try:
                    val = float(raw)
                    if 0 < val <= 180:
                        return val + 0.5
                except ValueError:
                    pass
        return 61.0

    def req(
        self,
        method: str,
        path: str,
        token: str | None = None,
        tenant: str | None = None,
        json_body: Any = None,
        headers: dict[str, str] | None = None,
        params: dict[str, Any] | None = None,
        use_actuator: bool = False,
        api_prefix: bool = True,
        retry_on_429: bool = True,
        retry_on_428: bool = True,
        raw_auth_header: str | None = None,
    ) -> _Resp:
        h: dict[str, str] = {"Accept": "application/json"}
        if raw_auth_header is not None:
            h["Authorization"] = raw_auth_header
        elif token is not None:
            h["Authorization"] = f"Bearer {token}"
        if tenant is not None:
            h["X-Academia-Id"] = tenant
        if headers:
            h.update(headers)

        root = self.actuator_base if use_actuator else self.base
        prefix = "" if use_actuator or not api_prefix else API
        url = f"{root}{prefix}{path}"
        if params:
            url += "?" + urllib.parse.urlencode(params)

        data = None
        if json_body is not None:
            data = json.dumps(json_body).encode("utf-8")
            h["Content-Type"] = "application/json"

        is_refresh = (not use_actuator) and path.rstrip("/") == "/auth/refresh"
        attempts = 4 if (retry_on_429 and not self.no_rate_limit_wait) else 1
        if retry_on_428 and self.captcha_token:
            attempts = max(attempts, 2)
        last_resp = _Resp(-1, "uninitialized", {}, path=path)
        for attempt in range(attempts):
            req = urllib.request.Request(url, data=data, headers=h, method=method)
            t0 = time.time()
            try:
                with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                    r = _Resp(
                        resp.status,
                        resp.read().decode("utf-8", "replace"),
                        dict(resp.headers),
                        time.time() - t0,
                        path=path,
                    )
            except urllib.error.HTTPError as e:
                r = _Resp(
                    e.code,
                    e.read().decode("utf-8", "replace"),
                    dict(e.headers),
                    time.time() - t0,
                    path=path,
                )
            except Exception as e:
                r = _Resp(-1, str(e), {}, time.time() - t0, path=path)

            if r.elapsed > 5.0:
                self.slow.append((method, path, r.status_code, round(r.elapsed, 1)))

            last_resp = r
            if r.status_code == 428:
                self.captcha_required.append((method, path))
                header_name = r.header("X-Captcha-Header") or self.captcha_header
                self.captcha_header = header_name
                if retry_on_428 and self.captcha_token and attempt < attempts - 1:
                    print(f"       .. 428 em {path}, reenviando com captcha ({header_name})")
                    h[header_name] = self.captcha_token
                    continue
            if r.status_code == 429:
                self.rate_limited.append((method, path))
                if retry_on_429 and not self.no_rate_limit_wait and attempt < attempts - 1:
                    wait_s = self._parse_retry_wait(r)
                    print(f"       .. 429 em {path}, aguardando janela do rate limiter ({wait_s:.1f}s)")
                    time.sleep(wait_s)
                    if is_refresh:
                        self.refresh_window_start = None
                        self.refresh_fail_count = 0
                    continue
            if is_refresh:
                now = time.time()
                if self.refresh_window_start is not None and (now - self.refresh_window_start) >= 61.0:
                    self.refresh_window_start = None
                    self.refresh_fail_count = 0
                if not (200 <= r.status_code < 300) and r.status_code not in (429, -1):
                    if self.refresh_window_start is None:
                        self.refresh_window_start = now
                    self.refresh_fail_count += 1
            return r
        return last_resp


# --------------------------------------------------------------------------- actors / API helpers

def register(
    c: Client,
    kind: str = "ACADEMIA",
    cpf: str | None = None,
    omit_cpf: bool = False,
    email: str | None = None,
    user_name: str | None = None,
    password: str = "Str0ng!Pass",
    document_number: str | None = None,
    retry_on_429: bool = True,
) -> tuple[_Resp, dict[str, Any]]:
    tag = rnd(8)
    payload: dict[str, Any] = {
        "email": email or f"{tag}@probe.test",
        "password": password,
        "userName": user_name or f"user_{tag}",
    }
    if not omit_cpf:
        payload["cpf"] = cpf if cpf is not None else cpf_valid()
    if kind == "ACADEMIA":
        payload.update(
            {
                "tenantType": "ACADEMIA",
                "tenantName": f"Gym {tag}",
                "documentNumber": document_number if document_number is not None else cnpj_valid(),
                "razaoSocial": f"Gym {tag} LTDA",
            }
        )
    elif kind == "PERSONAL":
        payload.update(
            {
                "tenantType": "PERSONAL_AUTONOMO",
                "tenantName": f"Personal {tag}",
            }
        )
    r = c.req("POST", "/auth/register", json_body=payload, retry_on_429=retry_on_429)
    return r, payload


def login(
    c: Client,
    login_value: str,
    password: str,
    tenant: str | None = None,
    retry_on_429: bool = True,
) -> tuple[_Resp, Any]:
    r = c.req(
        "POST",
        "/auth/login",
        tenant=tenant,
        json_body={"login": login_value, "password": password},
        retry_on_429=retry_on_429,
    )
    return r, body(r)


def me(c: Client, token: str) -> dict[str, Any]:
    return body_dict(c.req("GET", "/auth/me", token=token))


def tenant_id_of(c: Client, token: str) -> str | None:
    m = me(c, token)
    for key in ("tenantId", "activeTenantId", "academiaId"):
        tid = m.get(key)
        if isinstance(tid, str) and tid:
            return tid
    for key in ("tenantIds", "academiaIds"):
        v = m.get(key)
        if isinstance(v, (list, tuple, set)):
            for item in v:
                if isinstance(item, str) and item:
                    return item
    roles = m.get("academiaRoles") or m.get("academiaPermissoes")
    if isinstance(roles, dict) and roles:
        for k in roles.keys():
            if isinstance(k, str) and k:
                return k
    t = body(c.req("GET", "/tenants/my", token=token))
    if isinstance(t, dict) and isinstance(t.get("content"), list):
        t = t["content"]
    if isinstance(t, list) and t and isinstance(t[0], dict):
        tid = t[0].get("id")
        if isinstance(tid, str) and tid:
            return tid
    if isinstance(t, dict):
        tid = t.get("id")
        if isinstance(tid, str) and tid:
            return tid
    return None


class Actor:
    def __init__(self, c: Client, kind: str = "ACADEMIA", cpf: str | None = None, retry_on_429: bool = True):
        self.c = c
        r, p = register(c, kind, cpf=cpf, retry_on_429=retry_on_429)
        self.reg_status = r.status_code
        self.reg_body = body(r)
        self.payload = p
        reg_access, reg_refresh = tokens_of(self.reg_body)
        if reg_access and reg_refresh:
            self.access = reg_access
            self.refresh = reg_refresh
        else:
            _, lb = login(c, p["email"], p["password"], retry_on_429=retry_on_429)
            self.access, self.refresh = tokens_of(lb)
        if self.access:
            m = me(c, self.access)
            self.me_data = m
            self.user_id = m.get("userId") or m.get("id") or (
                self.reg_body.get("userId") if isinstance(self.reg_body, dict) else None
            )
            self.tenant = tenant_id_of(c, self.access)
        else:
            self.me_data = {}
            self.user_id = None
            self.tenant = None

    @property
    def ok(self) -> bool:
        return bool(self.access and self.tenant)


# --------------------------------------------------------------------------- runner

class ProbeRunner:
    def __init__(
        self,
        *,
        base: str = "http://localhost:8080",
        actuator_base: str | None = None,
        timeout: float = 15.0,
        jwt_secret: str | None = None,
        api_key: str | None = None,
        api_key_tenant: str | None = None,
        admin_email: str = "admin@proinsight.com",
        admin_password: str = "Admin@123",
        log_file: str | None = None,
        tiers: list[str] | None = None,
        areas: list[str] | None = None,
        ids: list[str] | None = None,
        test_rate_limit: bool = False,
        no_rate_limit_wait: bool = False,
        captcha_token: str | None = None,
        quiet: bool = False,
    ):
        self.base = base.rstrip("/")
        self.actuator_base = (actuator_base or base).rstrip("/")
        self.c = Client(
            self.base,
            actuator_base=self.actuator_base,
            timeout=timeout,
            no_rate_limit_wait=no_rate_limit_wait,
            captcha_token=captcha_token,
        )
        self.jwt_secret = jwt_secret
        self.api_key = api_key
        self.api_key_tenant = api_key_tenant
        self.admin_email = admin_email
        self.admin_password = admin_password
        self.log_file = log_file
        self.tiers = self._normalize_filter(tiers)
        self.areas = self._normalize_filter(areas)
        self.ids = self._normalize_filter(ids)
        self.test_rate_limit = bool(test_rate_limit)
        self.no_rate_limit_wait = bool(no_rate_limit_wait)
        self.quiet = bool(quiet)
        self.results: list[dict[str, Any]] = []

    @staticmethod
    def _normalize_filter(items: list[str] | None) -> set[str]:
        if not items:
            return set()
        out: set[str] = set()
        for item in items:
            for part in str(item).split(","):
                p = part.strip().upper()
                if p and p != "ALL":
                    out.add(p)
        return out

    def _tier_enabled(self, tier: str) -> bool:
        if not self.tiers:
            return True
        return tier.upper() in self.tiers

    def _matches_record_filter(self, probe_id: str, area: str, tier: str) -> bool:
        if self.tiers and tier.upper() not in self.tiers:
            return False
        if self.areas and not any(a in area.upper() for a in self.areas):
            return False
        if self.ids and probe_id.upper() not in self.ids:
            return False
        return True

    def _probe_wanted(self, probe_id: str, area: str, tier: str = "T1") -> bool:
        return self._matches_record_filter(probe_id, area, tier)

    def _group_enabled(self, specs: list[tuple[str, str, str]]) -> bool:
        return any(self._matches_record_filter(pid, area, tier) for pid, area, tier in specs)

    def record(
        self,
        probe_id: str,
        area: str,
        hypothesis: str,
        expected: Any,
        actual_status: Any,
        ok: bool,
        note: str = "",
        *,
        tier: str = "T1",
        status: str | None = None,
        elapsed_ms: int = 0,
        force: bool = False,
    ) -> None:
        if not force and not self._matches_record_filter(probe_id, area, tier):
            return
        st = status or ("PASS" if ok else "FAIL")
        final_ok = True if st == "SKIP" else bool(ok)
        entry = {
            "id": probe_id,
            "tier": tier,
            "area": area,
            "status": st,
            "hypothesis": hypothesis,
            "expected": str(expected),
            "actual": actual_status,
            "ok": final_ok,
            "elapsed_ms": elapsed_ms,
            "note": note,
        }
        self.results.append(entry)
        if not self.quiet:
            print(
                f"[{st:<4}] {probe_id:<6} {area:<14} exp={str(expected):<14} got={str(actual_status):<8} {hypothesis}"
                + (f"  -- {note}" if note else "")
            )

    def skip(self, probe_id: str, area: str, hypothesis: str, expected: Any, reason: str, *, tier: str = "T1") -> None:
        self.record(
            probe_id,
            area,
            hypothesis,
            expected,
            "SKIP",
            True,
            note=reason,
            tier=tier,
            status="SKIP",
        )

    def expect(
        self,
        probe_id: str,
        area: str,
        hypothesis: str,
        r: _Resp,
        allowed: Any,
        note: str = "",
        *,
        tier: str = "T1",
    ) -> bool:
        allowed_list = list(allowed) if isinstance(allowed, (list, tuple, set)) else [allowed]
        ok = r.status_code in allowed_list
        exp_str = "/".join(map(str, allowed_list))
        msg = note or ("" if ok else (r.text or "")[:180].replace("\n", " "))
        if not ok and self.no_rate_limit_wait and r.status_code == 428 and 428 not in allowed_list and "/auth/refresh" in r.path:
            msg = (msg + " " if msg else "") + "(428 em /auth/refresh: captcha exigido com --no-rate-limit-wait)"
        self.record(
            probe_id,
            area,
            hypothesis,
            exp_str,
            r.status_code,
            ok,
            msg,
            tier=tier,
            elapsed_ms=int(round(r.elapsed * 1000)),
        )
        return ok

    def _check_problem(
        self,
        r: _Resp,
        allowed: Any,
        *,
        require_no_store: bool = False,
        require_www_auth: bool = False,
    ) -> list[str]:
        allowed_list = list(allowed) if isinstance(allowed, (list, tuple, set)) else [allowed]
        reasons: list[str] = []
        if r.status_code not in allowed_list:
            reasons.append(f"status={r.status_code} not in {allowed_list}")
            if self.no_rate_limit_wait and r.status_code == 428 and "/auth/refresh" in r.path:
                reasons.append("428 em /auth/refresh: captcha exigido com --no-rate-limit-wait")

        ct = r.header("Content-Type")
        if "problem+json" not in ct.lower():
            reasons.append(f"Content-Type={ct!r} (expected application/problem+json)")

        b = body(r)
        if not isinstance(b, dict) or not b:
            reasons.append("empty/non-JSON body")
        else:
            for k in ("title", "detail"):
                val = b.get(k)
                if not isinstance(val, str) or not val.strip():
                    reasons.append(f"missing/blank RFC7807 '{k}'")
            if b.get("status") != r.status_code:
                reasons.append(f"body.status={b.get('status')!r} != {r.status_code}")

        if require_no_store:
            cc = r.header("Cache-Control").lower()
            if "no-store" not in cc:
                reasons.append(f"Cache-Control={cc!r} missing 'no-store'")

        if require_www_auth:
            wa = r.header("WWW-Authenticate")
            if "bearer" not in wa.lower():
                reasons.append(f"WWW-Authenticate={wa!r} missing 'Bearer'")

        return reasons

    def expect_problem(
        self,
        probe_id: str,
        area: str,
        hypothesis: str,
        r: _Resp,
        allowed: Any,
        *,
        tier: str = "T1",
        require_no_store: bool = False,
        require_www_auth: bool = False,
        extra_note: str = "",
    ) -> bool:
        allowed_list = list(allowed) if isinstance(allowed, (list, tuple, set)) else [allowed]
        reasons = self._check_problem(
            r,
            allowed_list,
            require_no_store=require_no_store,
            require_www_auth=require_www_auth,
        )
        ok = len(reasons) == 0
        note = "; ".join(reasons) if reasons else extra_note
        self.record(
            probe_id,
            area,
            hypothesis,
            "/".join(map(str, allowed_list)) + "+rfc7807",
            r.status_code,
            ok,
            note,
            tier=tier,
            elapsed_ms=int(round(r.elapsed * 1000)),
        )
        return ok

    def _login_admin(self) -> tuple[str | None, int]:
        lr, lb = login(self.c, self.admin_email, self.admin_password)
        tok, _ = tokens_of(lb)
        return tok, lr.status_code

    def _sleep_for_iat(self, seconds: float = 1.15) -> None:
        time.sleep(seconds)

    # ------------------------------------------------------------------ Tier 1 & 2: AUTHN-401 / ACTUATOR / API-KEY / TENANT-HDR
    def probes_authn(self, acad_a: Actor | None, admin_tok: str | None) -> None:
        c = self.c
        area = "AUTHN-401"

        if self._probe_wanted("A1", area, "T1"):
            self.expect("A1", area, "Sem token em rota protegida -> 401 (nao 403)", c.req("GET", "/auth/me"), 401)
        if self._probe_wanted("A2", area, "T1"):
            self.expect(
                "A2",
                area,
                "Sem token + X-Academia-Id em rota protegida -> 401 (nao 403)",
                c.req("GET", "/clientes", tenant="qualquer-tenant"),
                401,
            )
        if self._probe_wanted("A3", area, "T1"):
            self.expect("A3", area, "Bearer lixo -> 401", c.req("GET", "/auth/me", token="abc.def.ghi"), 401)

        if self._probe_wanted("A4", area, "T1"):
            bad_sig_jwt = forge_jwt(None, sub="admin", exp=int(time.time()) + 3600, include_jti=False)
            self.expect("A4", area, "JWT assinado com chave errada -> 401", c.req("GET", "/auth/me", token=bad_sig_jwt), 401)

        if self._probe_wanted("A5", area, "T1"):
            alg_none_jwt = forge_jwt(None, sub="admin", exp=int(time.time()) + 3600, include_jti=False, alg="none")
            self.expect("A5", area, "JWT alg=none -> 401", c.req("GET", "/auth/me", token=alg_none_jwt), 401)

        if self._probe_wanted("A6", area, "T1"):
            r_a6 = c.req(
                "POST",
                "/auth/login",
                tenant="tenant-velho-inexistente",
                json_body={"login": "x@x.com", "password": "wrong-password"},
            )
            self.expect("A6", area, "Login com X-Academia-Id velho NAO deve virar 403", r_a6, [400, 401])

        if self._probe_wanted("A7", area, "T1"):
            r_a7 = c.req("GET", "/auth/me")
            ct = r_a7.header("Content-Type")
            self.record("A7", area, "401 responde application/problem+json", "problem+json", ct[:35], "problem+json" in ct.lower())

        if self._probe_wanted("A8", area, "T1"):
            self.expect("A8", area, "Sem token em rota admin -> 401 (nao 403/404)", c.req("GET", "/sys-mgmt/v1/users"), 401)
        if self._probe_wanted("A9", area, "T1"):
            self.expect("A9", area, "API key falsa (pk_*) -> 401", c.req("GET", "/clientes", token="pk_fake_key_123"), 401)

        # A10: Empty Bearer
        if self._probe_wanted("A10", area, "T2"):
            r_a10_me = c.req("GET", "/auth/me", raw_auth_header="Bearer ")
            r_a10_cli = c.req("GET", "/clientes", raw_auth_header="Bearer ")
            reasons_me = self._check_problem(r_a10_me, 401, require_no_store=True, require_www_auth=True)
            reasons_cli = self._check_problem(r_a10_cli, 401, require_no_store=True, require_www_auth=True)
            reasons = [f"me: {m}" for m in reasons_me] + [f"cli: {m}" for m in reasons_cli]
            self.record(
                "A10",
                area,
                "Empty 'Bearer ' em /auth/me e /clientes -> 401 problem+json",
                "401+rfc7807",
                f"me={r_a10_me.status_code},cli={r_a10_cli.status_code}",
                len(reasons) == 0,
                note="; ".join(reasons),
                tier="T2",
            )

        # A11: Basic auth
        if self._probe_wanted("A11", area, "T2"):
            basic_hdr = "Basic " + base64.b64encode(b"user:pass").decode("ascii")
            self.expect_problem(
                "A11",
                area,
                "Basic auth em /auth/me -> 401 problem+json",
                c.req("GET", "/auth/me", raw_auth_header=basic_hdr),
                401,
                tier="T2",
                require_no_store=True,
                require_www_auth=True,
            )

        # A12: Expired JWT + foreign X-Academia-Id -> 401 (never 403)
        if self._probe_wanted("A12", area, "T2"):
            if self.jwt_secret:
                exp_jwt = forge_jwt(
                    self.jwt_secret,
                    sub=acad_a.payload["email"] if acad_a else "exp@probe.test",
                    user_id=acad_a.user_id if acad_a else "exp-user",
                    exp=int(time.time()) - 3600,
                    iat=int(time.time()) - 7200,
                )
                self.expect_problem(
                    "A12",
                    area,
                    "JWT expirado + X-Academia-Id estrangeiro -> 401 (nunca 403)",
                    c.req("GET", "/clientes", token=exp_jwt, tenant="foreign-tenant-id"),
                    401,
                    tier="T2",
                    require_no_store=True,
                    require_www_auth=True,
                )
            else:
                self.skip("A12", area, "JWT expirado + X-Academia-Id estrangeiro -> 401", 401, "Requer --jwt-secret", tier="T2")

        # A13: Missing jti JWT (signed with real secret)
        if self._probe_wanted("A13", area, "T2"):
            if self.jwt_secret and acad_a and acad_a.ok:
                no_jti_jwt = forge_jwt(
                    self.jwt_secret,
                    sub=acad_a.payload["email"],
                    user_id=acad_a.user_id,
                    include_jti=False,
                    academia_ids=[acad_a.tenant],
                )
                self.expect_problem(
                    "A13",
                    area,
                    "JWT assinado sem claim 'jti' -> 401 problem+json",
                    c.req("GET", "/clientes", token=no_jti_jwt, tenant=acad_a.tenant),
                    401,
                    tier="T2",
                    require_no_store=True,
                    require_www_auth=True,
                )
            else:
                self.skip("A13", area, "JWT assinado sem claim 'jti' -> 401", 401, "Requer --jwt-secret e actor valido", tier="T2")

        # A14: Unknown user JWT (signed with real secret)
        if self._probe_wanted("A14", area, "T2"):
            if self.jwt_secret:
                unknown_jwt = forge_jwt(
                    self.jwt_secret,
                    sub="ghost@probe.test",
                    user_id="nonexistent-user-id-" + rnd(),
                    academia_ids=["some-tenant"],
                )
                self.expect_problem(
                    "A14",
                    area,
                    "JWT assinado com userId inexistente -> 401 problem+json",
                    c.req("GET", "/clientes", token=unknown_jwt, tenant="some-tenant"),
                    401,
                    tier="T2",
                    require_no_store=True,
                    require_www_auth=True,
                )
            else:
                self.skip("A14", area, "JWT assinado com userId inexistente -> 401", 401, "Requer --jwt-secret", tier="T2")

        # A15: RFC 7807 + WWW-Authenticate + Cache-Control: no-store on 401 (including /auth/login bad creds)
        if self._probe_wanted("A15", area, "T2"):
            r_login_bad, _ = login(c, "nonexistent-a15@probe.test", "WrongPass!123")
            r_401_me = c.req("GET", "/auth/me")
            reasons_me = self._check_problem(r_401_me, 401, require_no_store=True, require_www_auth=True)
            reasons_login = self._check_problem(r_login_bad, 401, require_no_store=True, require_www_auth=True)
            reasons = [f"me: {m}" for m in reasons_me] + [f"login_bad: {m}" for m in reasons_login]
            self.record(
                "A15",
                area,
                "401 RFC 7807 + WWW-Authenticate + Cache-Control: no-store (incl. /auth/login)",
                "401+rfc7807",
                f"me={r_401_me.status_code},login={r_login_bad.status_code}",
                len(reasons) == 0,
                note="; ".join(reasons) if reasons else f"ct_login={r_login_bad.header('Content-Type')}",
                tier="T2",
            )

        # A16: Actuator security (/actuator/health, /actuator/prometheus, /actuator/metrics)
        act_area = "ACTUATOR"
        if self._probe_wanted("A16", act_area, "T2"):
            prom_hdrs = {"Accept": "text/plain, application/openmetrics-text, */*"}
            r_health = c.req("GET", "/actuator/health", use_actuator=True)
            r_prom_anon = c.req("GET", "/actuator/prometheus", headers=prom_hdrs, use_actuator=True)
            r_met_anon = c.req("GET", "/actuator/metrics", use_actuator=True)
            r_prom_user = c.req("GET", "/actuator/prometheus", token=acad_a.access, tenant=acad_a.tenant, headers=prom_hdrs, use_actuator=True) if (acad_a and acad_a.ok) else None
            r_met_user = c.req("GET", "/actuator/metrics", token=acad_a.access, tenant=acad_a.tenant, use_actuator=True) if (acad_a and acad_a.ok) else None
            r_prom_adm = c.req("GET", "/actuator/prometheus", token=admin_tok, headers=prom_hdrs, use_actuator=True) if admin_tok else None
            r_met_adm = c.req("GET", "/actuator/metrics", token=admin_tok, use_actuator=True) if admin_tok else None

            issues: list[str] = []
            if r_health.status_code != 200:
                issues.append(f"health={r_health.status_code}")
            if r_prom_anon.status_code != 401:
                issues.append(f"prom_anon={r_prom_anon.status_code}")
            if r_met_anon.status_code != 401:
                issues.append(f"met_anon={r_met_anon.status_code}")
            if acad_a and acad_a.ok:
                if r_prom_user and r_prom_user.status_code != 403:
                    issues.append(f"prom_user={r_prom_user.status_code}")
                if r_met_user and r_met_user.status_code != 403:
                    issues.append(f"met_user={r_met_user.status_code}")
            else:
                issues.append("acad_a_indisponivel")
            if admin_tok:
                if r_prom_adm and r_prom_adm.status_code != 200:
                    issues.append(f"prom_admin={r_prom_adm.status_code}")
                if r_met_adm and r_met_adm.status_code != 200:
                    issues.append(f"met_admin={r_met_adm.status_code}")
            else:
                issues.append("admin_tok_ausente")

            self.record(
                "A16",
                act_area,
                "/actuator/health=200; /prometheus & /metrics -> 401 anon, 403 user, 200 SUPER_ADMIN",
                "200/401/403/200",
                f"h={r_health.status_code},anon={r_prom_anon.status_code}/{r_met_anon.status_code}",
                len(issues) == 0,
                note="; ".join(issues),
                tier="T2",
            )

        # A17: Valid pk_* API key isolation & user-only endpoint 401
        ak_area = "API-KEY"
        if self._probe_wanted("A17", ak_area, "T2"):
            if self.api_key and self.api_key_tenant:
                foreign_tenant = "foreign-tenant-" + rnd()
                r_ak_ok = c.req("GET", "/clientes", token=self.api_key, tenant=self.api_key_tenant)
                r_ak_for = c.req("GET", "/clientes", token=self.api_key, tenant=foreign_tenant)
                r_ak_onb = c.req("POST", "/onboarding/personal", token=self.api_key, json_body={"name": "AK"})
                r_ak_my = c.req("GET", "/tenants/my", token=self.api_key)
                r_ak_me = c.req("GET", "/auth/me", token=self.api_key)
                r_ak_byo = c.req("GET", f"/academias/by-owner/{acad_a.user_id if acad_a and acad_a.user_id else 'u1'}", token=self.api_key)
                ak_ok = (
                    r_ak_ok.status_code == 200
                    and r_ak_for.status_code == 403
                    and r_ak_onb.status_code == 401
                    and r_ak_my.status_code == 401
                    and r_ak_me.status_code == 401
                    and r_ak_byo.status_code in (401, 403)
                )
                self.record(
                    "A17",
                    ak_area,
                    "API key valida: 200 proprio tenant, 403 estrangeiro, 401 em rotas de usuario",
                    "200/403/401",
                    f"ok={r_ak_ok.status_code},for={r_ak_for.status_code},user={r_ak_onb.status_code}/{r_ak_my.status_code}/{r_ak_me.status_code}/{r_ak_byo.status_code}",
                    ak_ok,
                    tier="T2",
                )
            else:
                self.skip(
                    "A17",
                    ak_area,
                    "API key valida: isolamento tenant e 401 em rotas de usuario",
                    "200/403/401",
                    "Requer --api-key e --api-key-tenant",
                    tier="T2",
                )

        # A18: Authenticated user missing X-Academia-Id -> 403 on /clientes
        if self._probe_wanted("A18", "TENANT-HDR", "T2"):
            if acad_a and acad_a.ok:
                self.expect_problem(
                    "A18",
                    "TENANT-HDR",
                    "Usuario autenticado sem X-Academia-Id em GET /clientes -> 403 problem+json",
                    c.req("GET", "/clientes", token=acad_a.access),
                    403,
                    tier="T2",
                )
            else:
                self.skip("A18", "TENANT-HDR", "Missing X-Academia-Id -> 403", 403, "Actor A indisponivel", tier="T2")

    # ------------------------------------------------------------------ Tier 1 & 2: CPF / MODELO / ENUM-A1
    def probes_cpf(self, acad_a: Actor | None, acad_b: Actor | None) -> None:
        c = self.c
        area = "CPF/MODELO"

        if self._probe_wanted("B1", area, "T1"):
            r, _ = register(c, "PERSONAL", omit_cpf=True)
            self.expect("B1", area, "Registro SEM CPF deve ser rejeitado", r, 400)

        if self._probe_wanted("B2", area, "T1"):
            r, _ = register(c, "PERSONAL", cpf="")
            self.expect("B2", area, "Registro com CPF vazio deve ser rejeitado", r, 400)

        if self._probe_wanted("B3", area, "T1"):
            r, _ = register(c, "PERSONAL", cpf="11111111111")
            self.expect("B3", area, "CPF com digitos repetidos (invalido) rejeitado", r, 400)

        if self._probe_wanted("B4", area, "T1"):
            r, _ = register(c, "PERSONAL", cpf="12345678900")
            self.expect("B4", area, "CPF com DV errado rejeitado", r, 400)

        want_b5 = self._probe_wanted("B5", area, "T1")
        want_b15 = self._probe_wanted("B15", area, "T2")
        cpf_b5: str | None = None
        r1_b5: _Resp | None = None
        if want_b5:
            cpf_b5 = cpf_valid()
            r1_b5, _ = register(c, "PERSONAL", cpf=fmt_cpf(cpf_b5))
            r2_b5, _ = register(c, "PERSONAL", cpf=cpf_b5)
            ok_b5 = r1_b5.status_code in (200, 201) and r2_b5.status_code in (400, 409)
            self.record(
                "B5",
                area,
                "CPF formatado e sem mascara = mesmo CPF (duplicado bloqueado)",
                "1a ok/2a 409",
                f"{r1_b5.status_code}/{r2_b5.status_code}",
                ok_b5,
            )

        # B15: digit normalization check on formatted-CPF registered user
        if want_b15:
            if r1_b5 is None or cpf_b5 is None:
                cpf_b5 = cpf_valid()
                r1_b5, _ = register(c, "PERSONAL", cpf=fmt_cpf(cpf_b5))
            tok_b5, _ = tokens_of(body(r1_b5))
            if tok_b5:
                m_b5 = me(c, tok_b5)
                cpf_ret = m_b5.get("cpf")
                ok_b15 = isinstance(cpf_ret, str) and len(cpf_ret) == 11 and cpf_ret.isdigit() and cpf_ret == cpf_b5
                self.record(
                    "B15",
                    area,
                    "Normalizacao de digitos: registro com CPF formatado retorna 11 digitos em /auth/me",
                    cpf_b5,
                    repr(cpf_ret),
                    ok_b15,
                    tier="T2",
                )
            else:
                self.skip("B15", area, "Normalizacao de CPF em /auth/me", "11 digitos", "Registro B15 nao retornou token", tier="T2")

        # B6, B7 & B10 share `pers`
        want_b6 = self._probe_wanted("B6", area, "T1")
        want_b7 = self._probe_wanted("B7", area, "T1")
        want_b10 = self._probe_wanted("B10", "ENUM-A1", "T2")
        pers: Actor | None = None
        if want_b6 or want_b7 or want_b10:
            pers = Actor(c, "PERSONAL")

        if want_b6 or want_b7:
            assert pers is not None
            if pers.access:
                if want_b6:
                    r_b6 = c.req("PATCH", "/auth/me", token=pers.access, json_body={"cpf": ""})
                    after_cpf = me(c, pers.access).get("cpf")
                    ok_b6 = r_b6.status_code == 400 and bool(after_cpf)
                    self.record(
                        "B6",
                        area,
                        "PATCH /auth/me com cpf='' rejeitado (400) e CPF preservado",
                        "400 + mantido",
                        f"{r_b6.status_code} cpf={after_cpf!r}",
                        ok_b6,
                    )
                if want_b7:
                    r_b7 = c.req("PATCH", "/auth/me", token=pers.access, json_body={"cpf": "00000000000"})
                    self.expect("B7", area, "PATCH /auth/me com CPF invalido rejeitado", r_b7, 400)
            else:
                if want_b6:
                    self.record("B6", area, "PATCH /auth/me nao pode apagar CPF (precondicao)", "token", pers.reg_status, False)
                if want_b7:
                    self.record("B7", area, "PATCH /auth/me com CPF invalido (precondicao)", "token", pers.reg_status, False)

        # B8 & B9
        if self._probe_wanted("B8", area, "T1"):
            tag = rnd()
            r_b8 = c.req(
                "POST",
                "/auth/register",
                json_body={
                    "email": f"{tag}@probe.test",
                    "password": "Str0ng!Pass",
                    "userName": f"u_{tag}",
                    "cpf": cpf_valid(),
                    "tenantType": "ACADEMIA",
                    "tenantName": "Gym sem cnpj",
                },
            )
            self.expect("B8", area, "ACADEMIA sem CNPJ deve ser rejeitada", r_b8, 400)

        if self._probe_wanted("B9", area, "T1"):
            tag2 = rnd()
            r_b9 = c.req(
                "POST",
                "/auth/register",
                json_body={
                    "email": f"{tag2}@probe.test",
                    "password": "Str0ng!Pass",
                    "userName": f"u_{tag2}",
                    "cpf": cpf_valid(),
                    "tenantType": "ACADEMIA",
                    "tenantName": "Gym cnpj ruim",
                    "documentNumber": "11111111111111",
                },
            )
            self.expect("B9", area, "ACADEMIA com CNPJ invalido deve ser rejeitada", r_b9, 400)

        # B10: A1 /auth/register anti-enumeration
        if want_b10:
            if pers and pers.access:
                r_dup_email, _ = register(c, "PERSONAL", email=pers.payload["email"], cpf=cpf_valid())
                r_dup_uname, _ = register(c, "PERSONAL", user_name=pers.payload["userName"], cpf=cpf_valid())
                r_dup_cpf, _ = register(c, "PERSONAL", cpf=pers.payload["cpf"])
                statuses = [r_dup_email.status_code, r_dup_uname.status_code, r_dup_cpf.status_code]
                msgs = []
                for rx in (r_dup_email, r_dup_uname, r_dup_cpf):
                    bd = body_dict(rx)
                    raw_msg = bd.get("detail") or bd.get("message") or ""
                    msgs.append(str(raw_msg).strip())
                leaks = any(
                    any(kw in m.lower() for kw in ("email já", "nome de usuário já", "cpf já"))
                    for m in msgs
                )
                ok_b10 = (
                    len(set(statuses)) == 1
                    and statuses[0] in (400, 409)
                    and len(set(msgs)) == 1
                    and bool(msgs[0])
                    and not leaks
                )
                self.record(
                    "B10",
                    "ENUM-A1",
                    "Anti-enumeracao /auth/register: dup email/userName/CPF retornam status e mensagem generica identicos",
                    "status+msg identicos",
                    f"st={statuses}",
                    ok_b10,
                    note="" if ok_b10 else f"msgs={msgs}",
                    tier="T2",
                )
            else:
                self.skip("B10", "ENUM-A1", "Anti-enumeracao /auth/register", "identicos", "Actor personal falhou", tier="T2")

        # B11..B14 using acad_a and acad_b
        want_b11 = self._probe_wanted("B11", area, "T2")
        want_b12 = self._probe_wanted("B12", area, "T2")
        want_b13 = self._probe_wanted("B13", area, "T2")
        want_b14 = self._probe_wanted("B14", area, "T2")
        if not any((want_b11, want_b12, want_b13, want_b14)):
            return

        if not (acad_a and acad_a.ok and acad_b and acad_b.ok):
            for bid, want_b in (("B11", want_b11), ("B12", want_b12), ("B13", want_b13), ("B14", want_b14)):
                if want_b:
                    self.skip(bid, area, f"Probe {bid}", "400/409", "Actors A/B indisponiveis", tier="T2")
            return

        # B11: POST /users missing/invalid CPF (400) & duplicate CPF (409)
        if want_b11:
            r_u_miss = c.req(
                "POST",
                "/users",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body={
                    "userName": f"u11a_{rnd()}",
                    "email": f"u11a_{rnd()}@probe.test",
                    "password": "Str0ng!Pass",
                    "academiaRoles": {acad_a.tenant: ["role_evaluator"]},
                },
            )
            r_u_bad = c.req(
                "POST",
                "/users",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body={
                    "userName": f"u11b_{rnd()}",
                    "email": f"u11b_{rnd()}@probe.test",
                    "password": "Str0ng!Pass",
                    "cpf": "11111111111",
                    "academiaRoles": {acad_a.tenant: ["role_evaluator"]},
                },
            )
            r_u_dup = c.req(
                "POST",
                "/users",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body={
                    "userName": f"u11c_{rnd()}",
                    "email": f"u11c_{rnd()}@probe.test",
                    "password": "Str0ng!Pass",
                    "cpf": fmt_cpf(acad_b.payload["cpf"]),
                    "academiaRoles": {acad_a.tenant: ["role_evaluator"]},
                },
            )
            ok_b11 = r_u_miss.status_code == 400 and r_u_bad.status_code == 400 and r_u_dup.status_code == 409
            self.record(
                "B11",
                area,
                "POST /users: CPF ausente/invalido -> 400; CPF duplicado -> 409",
                "400/400/409",
                f"{r_u_miss.status_code}/{r_u_bad.status_code}/{r_u_dup.status_code}",
                ok_b11,
                tier="T2",
            )

        # B12: POST /clientes/com-imc missing/invalid CPF (400) & dup CPF (409)
        cpf_imc: str | None = None
        if want_b12:
            cpf_imc = cpf_valid()
            base_imc = {
                "fullName": "Cliente IMC",
                "email": f"imc_{rnd()}@probe.test",
                "phone": "11999990000",
                "cpf": fmt_cpf(cpf_imc),
                "dataNascimento": "1992-05-05",
                "sexo": "MASCULINO",
                "academiaId": acad_a.tenant,
                "avaliadorId": acad_a.user_id,
                "pesoGramas": 75000,
                "alturaCm": 175,
            }
            no_cpf_imc = dict(base_imc, email=f"imc_m_{rnd()}@probe.test")
            no_cpf_imc.pop("cpf")
            r_imc_miss = c.req("POST", "/clientes/com-imc", token=acad_a.access, tenant=acad_a.tenant, json_body=no_cpf_imc)
            r_imc_bad = c.req(
                "POST",
                "/clientes/com-imc",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body=dict(base_imc, email=f"imc_b_{rnd()}@probe.test", cpf="12345678900"),
            )
            r_imc_ok = c.req("POST", "/clientes/com-imc", token=acad_a.access, tenant=acad_a.tenant, json_body=base_imc)
            r_imc_dup = c.req(
                "POST",
                "/clientes/com-imc",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body=dict(base_imc, email=f"imc_d_{rnd()}@probe.test", cpf=cpf_imc),
            )
            ok_b12 = (
                r_imc_miss.status_code == 400
                and r_imc_bad.status_code == 400
                and r_imc_ok.status_code in (200, 201)
                and r_imc_dup.status_code == 409
            )
            self.record(
                "B12",
                area,
                "POST /clientes/com-imc: CPF ausente/invalido -> 400; dup -> 409",
                "400/400/201/409",
                f"{r_imc_miss.status_code}/{r_imc_bad.status_code}/{r_imc_ok.status_code}/{r_imc_dup.status_code}",
                ok_b12,
                tier="T2",
            )

        # B13: PUT /clientes/{id} blank/invalid CPF (400) & dup CPF (409)
        if want_b13:
            if cpf_imc is None:
                cpf_imc = cpf_valid()
                c.req(
                    "POST",
                    "/clientes",
                    token=acad_a.access,
                    tenant=acad_a.tenant,
                    json_body={
                        "fullName": "Cliente Dup Ref",
                        "email": f"cdup_{rnd()}@probe.test",
                        "phone": "11999990000",
                        "cpf": cpf_imc,
                        "dataNascimento": "1992-05-05",
                        "sexo": "MASCULINO",
                        "academiaId": acad_a.tenant,
                        "avaliadorId": acad_a.user_id,
                    },
                )
            cpf_c2 = cpf_valid()
            r_c2 = c.req(
                "POST",
                "/clientes",
                token=acad_a.access,
                tenant=acad_a.tenant,
                json_body={
                    "fullName": "Cliente Put",
                    "email": f"c2_{rnd()}@probe.test",
                    "phone": "11999990000",
                    "cpf": cpf_c2,
                    "dataNascimento": "1990-01-01",
                    "sexo": "FEMININO",
                    "academiaId": acad_a.tenant,
                    "avaliadorId": acad_a.user_id,
                },
            )
            c2_id = body_dict(r_c2).get("id")
            if c2_id:
                put_base = {
                    "fullName": "Cliente Put",
                    "email": f"c2upd_{rnd()}@probe.test",
                    "phone": "11999990000",
                    "dataNascimento": "1990-01-01",
                    "sexo": "FEMININO",
                    "academiaId": acad_a.tenant,
                    "avaliadorId": acad_a.user_id,
                }
                r_p_blank = c.req(
                    "PUT",
                    f"/clientes/{c2_id}",
                    token=acad_a.access,
                    tenant=acad_a.tenant,
                    json_body=dict(put_base, cpf=""),
                )
                r_p_bad = c.req(
                    "PUT",
                    f"/clientes/{c2_id}",
                    token=acad_a.access,
                    tenant=acad_a.tenant,
                    json_body=dict(put_base, cpf="11111111111"),
                )
                r_p_dup = c.req(
                    "PUT",
                    f"/clientes/{c2_id}",
                    token=acad_a.access,
                    tenant=acad_a.tenant,
                    json_body=dict(put_base, cpf=fmt_cpf(cpf_imc)),
                )
                ok_b13 = r_p_blank.status_code == 400 and r_p_bad.status_code == 400 and r_p_dup.status_code == 409
                self.record(
                    "B13",
                    area,
                    "PUT /clientes/{id}: CPF vazio/invalido -> 400; dup CPF -> 409",
                    "400/400/409",
                    f"{r_p_blank.status_code}/{r_p_bad.status_code}/{r_p_dup.status_code}",
                    ok_b13,
                    tier="T2",
                )
            else:
                self.record("B13", area, "PUT /clientes/{id} (precondicao criacao cliente)", "201", r_c2.status_code, False, tier="T2")

        # B14: PATCH /auth/me duplicate CPF -> 409
        if want_b14:
            r_b14 = c.req(
                "PATCH",
                "/auth/me",
                token=acad_b.access,
                json_body={"cpf": fmt_cpf(acad_a.payload["cpf"])},
            )
            self.expect("B14", area, "PATCH /auth/me com CPF duplicado de outro usuario -> 409", r_b14, 409, tier="T2")

    # ------------------------------------------------------------------ Tier 1 & 2: REFRESH / SESSION
    def probes_refresh(self) -> None:
        c = self.c
        area = "REFRESH"

        want_c1 = self._probe_wanted("C1", area, "T1")
        want_c2 = self._probe_wanted("C2", area, "T1")
        want_c3 = self._probe_wanted("C3", area, "T1")
        want_c4 = self._probe_wanted("C4", area, "T1")
        want_c5 = self._probe_wanted("C5", area, "T1")
        want_c6 = self._probe_wanted("C6", area, "T1")
        want_c7 = self._probe_wanted("C7", area, "T1")
        want_c8 = self._probe_wanted("C8", area, "T1")
        want_c9 = self._probe_wanted("C9", area, "T1")
        want_c10 = self._probe_wanted("C10", area, "T2")
        want_c11 = self._probe_wanted("C11", area, "T2")

        if any((want_c1, want_c2, want_c3, want_c4, want_c5, want_c6)):
            a = Actor(c, "PERSONAL")
            if not (a.access and a.refresh):
                self.record("C0", area, "Precondicao: login retorna access+refresh", "tokens", "ausentes", False, force=True)
                return

            new_refresh = None
            if want_c1 or want_c2 or want_c3:
                r1 = c.req("POST", "/auth/refresh", json_body={"refreshToken": a.refresh})
                b1 = body(r1)
                _, new_refresh = tokens_of(b1)
                if want_c1:
                    self.expect("C1", area, "Refresh valido gera novo par", r1, 200)

            if want_c2:
                r2 = c.req("POST", "/auth/refresh", json_body={"refreshToken": a.refresh})
                self.expect("C2", area, "Reuso de refresh token ja rotacionado -> 401", r2, 401)

            if want_c3:
                if not want_c2:
                    c.req("POST", "/auth/refresh", json_body={"refreshToken": a.refresh})
                if new_refresh:
                    r3 = c.req("POST", "/auth/refresh", json_body={"refreshToken": new_refresh})
                    self.expect(
                        "C3",
                        area,
                        "Apos reuso detectado, familia revogada (novo refresh -> 401)",
                        r3,
                        401,
                        note="sem deteccao de reuso, atacante que roubou o token antigo mantem sessao",
                    )
                else:
                    self.skip("C3", area, "Familia revogada apos reuso", 401, "C1 nao retornou new_refresh")

            if want_c4:
                self.expect("C4", area, "Refresh token lixo -> 401 (nao 400/500)", c.req("POST", "/auth/refresh", json_body={"refreshToken": "lixo"}), 401)
            if want_c5:
                self.expect("C5", area, "Refresh token ausente -> 400/401", c.req("POST", "/auth/refresh", json_body={}), [400, 401])
            if want_c6:
                self.expect("C6", area, "Access token usado como refresh -> 401", c.req("POST", "/auth/refresh", json_body={"refreshToken": a.access}), 401)

        if want_c7 or want_c8:
            b = Actor(c, "PERSONAL")
            if b.access and b.refresh:
                c.req("POST", "/auth/logout", token=b.access, json_body={"refreshToken": b.refresh})
                if want_c7:
                    self.expect("C7", area, "Access token apos logout -> 401", c.req("GET", "/auth/me", token=b.access), 401)
                if want_c8:
                    self.expect("C8", area, "Refresh token apos logout -> 401", c.req("POST", "/auth/refresh", json_body={"refreshToken": b.refresh}), 401)
            else:
                if want_c7:
                    self.skip("C7", area, "Access token apos logout -> 401", 401, "Actor b falhou")
                if want_c8:
                    self.skip("C8", area, "Refresh token apos logout -> 401", 401, "Actor b falhou")

        # C9 & C10: password change revokes refresh token AND pre-existing JWT (tokenValidAfter)
        if want_c9 or want_c10:
            d = Actor(c, "PERSONAL")
            if d.access and d.refresh:
                r_d2, d2_body = login(c, d.payload["email"], d.payload["password"])
                d2_access, _ = tokens_of(d2_body)
                if want_c10 and (r_d2.status_code != 200 or not d2_access):
                    if want_c9:
                        self._sleep_for_iat(1.15)
                        r_pw = c.req(
                            "PUT",
                            "/auth/me/password",
                            token=d.access,
                            json_body={
                                "currentPassword": d.payload["password"],
                                "newPassword": "N3w!Strong9",
                                "oldPassword": d.payload["password"],
                            },
                        )
                        if r_pw.status_code in (200, 204):
                            self.expect("C9", area, "Refresh antigo invalido apos troca de senha", c.req("POST", "/auth/refresh", json_body={"refreshToken": d.refresh}), 401)
                        else:
                            self.record("C9", area, "Troca de senha (precondicao)", "200/204", r_pw.status_code, False, (r_pw.text or "")[:120])
                    self.record(
                        "C10",
                        area,
                        "Troca de senha revoga JWT atual e de outro dispositivo (tokenValidAfter) -> 401",
                        "401/401",
                        f"d2_login={r_d2.status_code}",
                        False,
                        note=f"2o dispositivo login falhou ({r_d2.status_code})",
                        tier="T2",
                    )
                else:
                    self._sleep_for_iat(1.15)
                    r_pw = c.req(
                        "PUT",
                        "/auth/me/password",
                        token=d.access,
                        json_body={
                            "currentPassword": d.payload["password"],
                            "newPassword": "N3w!Strong9",
                            "oldPassword": d.payload["password"],
                        },
                    )
                    if r_pw.status_code in (200, 204):
                        if want_c9:
                            self.expect("C9", area, "Refresh antigo invalido apos troca de senha", c.req("POST", "/auth/refresh", json_body={"refreshToken": d.refresh}), 401)
                        if want_c10:
                            assert d2_access is not None
                            r_c10_self = c.req("GET", "/auth/me", token=d.access)
                            r_c10_dev2 = c.req("GET", "/auth/me", token=d2_access)
                            ok_c10 = r_c10_self.status_code == 401 and r_c10_dev2.status_code == 401
                            self.record(
                                "C10",
                                area,
                                "Troca de senha revoga JWT atual e de outro dispositivo (tokenValidAfter) -> 401",
                                "401/401",
                                f"{r_c10_self.status_code}/{r_c10_dev2.status_code}",
                                ok_c10,
                                tier="T2",
                            )
                    else:
                        if want_c9:
                            self.record("C9", area, "Troca de senha (precondicao)", "200/204", r_pw.status_code, False, (r_pw.text or "")[:120])
                        if want_c10:
                            self.record("C10", area, "Revogacao de JWT na troca de senha", "401/401", f"pw={r_pw.status_code}", False, (r_pw.text or "")[:120], tier="T2")
            else:
                if want_c9:
                    self.record("C9", area, "Refresh antigo invalido apos troca de senha", 401, d.reg_status, False, "Actor d falhou")
                if want_c10:
                    self.record("C10", area, "Troca de senha revoga JWTs", "401/401", d.reg_status, False, "Actor d falhou", tier="T2")

        # C11: forgot-password + reset-password
        if want_c11:
            e = Actor(c, "PERSONAL")
            if e.access and e.refresh:
                r_e2, e2_body = login(c, e.payload["email"], e.payload["password"])
                e2_access, _ = tokens_of(e2_body)
                self._sleep_for_iat(1.15)
                r_forgot = c.req("POST", "/auth/forgot-password", json_body={"email": e.payload["email"]})
                forgot_ok = r_forgot.status_code == 200 and not (r_forgot.text or "").strip()
                reset_tok = extract_reset_token_from_log(self.log_file, e.payload["email"]) if self.log_file else None
                if not reset_tok:
                    if not forgot_ok:
                        self.record(
                            "C11",
                            area,
                            "forgot-password retorna 200 corpo vazio",
                            "200 empty",
                            f"{r_forgot.status_code} len={len(r_forgot.text or '')}",
                            False,
                            tier="T2",
                        )
                    else:
                        self.skip(
                            "C11",
                            area,
                            "forgot-password + reset-password revoga JWT/RT/senha e token e uso unico",
                            "200/204/401",
                            "forgot-password=200 vazio OK; forneca --log-file para validar reset-password",
                            tier="T2",
                        )
                elif r_e2.status_code != 200 or not e2_access:
                    self.record(
                        "C11",
                        area,
                        "forgot-password + reset-password revoga JWT/RT/senha antiga e garante uso unico",
                        "204/401/401/401/200/4xx",
                        f"e2_login={r_e2.status_code}",
                        False,
                        note=f"2o dispositivo login falhou ({r_e2.status_code})",
                        tier="T2",
                    )
                else:
                    new_pw = "R3c0v3r3d!99"
                    r_reset = c.req("POST", "/auth/reset-password", json_body={"token": reset_tok, "newPassword": new_pw})
                    r_old_jwt = c.req("GET", "/auth/me", token=e2_access)
                    r_old_rt = c.req("POST", "/auth/refresh", json_body={"refreshToken": e.refresh})
                    r_old_pw, _ = login(c, e.payload["email"], e.payload["password"])
                    r_new_pw, _ = login(c, e.payload["email"], new_pw)
                    r_replay = c.req("POST", "/auth/reset-password", json_body={"token": reset_tok, "newPassword": "Another!99"})
                    ok_c11 = (
                        forgot_ok
                        and r_reset.status_code in (200, 204)
                        and r_old_jwt.status_code == 401
                        and r_old_rt.status_code == 401
                        and r_old_pw.status_code == 401
                        and r_new_pw.status_code == 200
                        and r_replay.status_code in (400, 401, 404, 410)
                    )
                    self.record(
                        "C11",
                        area,
                        "forgot-password + reset-password revoga JWT/RT/senha antiga e garante uso unico",
                        "204/401/401/401/200/4xx",
                        f"rst={r_reset.status_code},jwt={r_old_jwt.status_code},rt={r_old_rt.status_code},old={r_old_pw.status_code},new={r_new_pw.status_code},rep={r_replay.status_code}",
                        ok_c11,
                        tier="T2",
                    )
            else:
                self.record("C11", area, "forgot/reset password lifecycle", "200/204/401", e.reg_status, False, "Actor e falhou", tier="T2")

    # ------------------------------------------------------------------ Tier 1: DEACTIVATE
    def probes_admin_deactivate(self, admin_tok: str | None, admin_status: int) -> None:
        c = self.c
        area = "DEACTIVATE"
        want_d2 = self._probe_wanted("D2", area, "T1")
        want_d3 = self._probe_wanted("D3", area, "T1")
        want_d4 = self._probe_wanted("D4", area, "T1")
        want_d5 = self._probe_wanted("D5", area, "T1")
        want_d6 = self._probe_wanted("D6", area, "T2")
        if not any((want_d2, want_d3, want_d4, want_d5, want_d6)):
            return
        if not admin_tok:
            self.record("D0", area, "Precondicao: login admin default", "token", admin_status, False, force=True)
            return
        victim = Actor(c, "PERSONAL")
        if not victim.user_id:
            self.record("D1", area, "Criacao de usuario vitima (precondicao)", "userId", victim.reg_status, False, force=True)
            return
        r = c.req("PATCH", f"/sys-mgmt/v1/users/{victim.user_id}/toggle-active", token=admin_tok)
        if r.status_code not in (200, 204):
            self.record("D1", area, "SuperAdmin desativa usuario (precondicao)", "200/204", r.status_code, False, (r.text or "")[:120], force=True)
            return
        if want_d2:
            self.expect("D2", area, "Access token de usuario desativado -> 401", c.req("GET", "/auth/me", token=victim.access), 401)
        if want_d3:
            self.expect("D3", area, "Refresh de usuario desativado -> 401", c.req("POST", "/auth/refresh", json_body={"refreshToken": victim.refresh}), 401)
        if want_d4:
            lr, _ = login(c, victim.payload["email"], victim.payload["password"])
            self.expect("D4", area, "Login de usuario desativado bloqueado", lr, [401, 403, 423])
        if want_d5 or want_d6:
            # Tier 5: o JWT emitido antes da desativacao nao pode voltar a valer apos a reativacao.
            r_rea = c.req("PATCH", f"/sys-mgmt/v1/users/{victim.user_id}/toggle-active", token=admin_tok)
            if r_rea.status_code not in (200, 204):
                self.record("D5", area, "Reativacao de usuario (precondicao)", "200/204", r_rea.status_code,
                            False, (r_rea.text or "")[:120], force=True)
                return
            if want_d5:
                self.expect("D5", area,
                            "JWT antigo continua invalido apos reativacao (tokenValidAfter)",
                            c.req("GET", "/auth/me", token=victim.access), 401)
            if want_d6:
                lr2, lb2 = login(c, victim.payload["email"], victim.payload["password"])
                fresh2 = tokens_of(lb2)[0] if lb2 else None
                self.expect("D6", area, "Login apos reativacao volta a funcionar",
                            c.req("GET", "/auth/me", token=fresh2) if fresh2 else _Resp(-1, "", {}),
                            200, tier="T2")

    # ------------------------------------------------------------------ Tier 1 & 2: TENANT DEACTIVATION
    def probes_tenant_deactivate(self, admin_tok: str | None, admin_status: int) -> None:
        c = self.c
        area = "TENANT-DEACT"
        want_g1 = self._probe_wanted("G1", area, "T1")
        want_g2 = self._probe_wanted("G2", area, "T1")
        want_g3 = self._probe_wanted("G3", area, "T1")
        if not any((want_g1, want_g2, want_g3)):
            return
        if not admin_tok:
            self.record("G0", area, "Precondicao: login admin default", "token", admin_status, False, force=True)
            return
        owner = Actor(c, "ACADEMIA")
        if not owner.ok:
            self.record("G0", area, "Precondicao: academia com tenant", "ok", owner.reg_status,
                        False, f"owner reg={owner.reg_status}", force=True)
            return
        r = c.req("PATCH", f"/sys-mgmt/v1/tenants/{owner.tenant}/toggle-active", token=admin_tok)
        if r.status_code not in (200, 204):
            self.record("G0", area, "SuperAdmin desativa tenant (precondicao)", "200/204",
                        r.status_code, False, (r.text or "")[:120], force=True)
            return
        if want_g1:
            self.expect("G1", area, "Access token de usuario de tenant desativado -> 401",
                        c.req("GET", "/auth/me", token=owner.access), 401)
        if want_g2:
            self.expect("G2", area, "Refresh de usuario de tenant desativado -> 401",
                        c.req("POST", "/auth/refresh", json_body={"refreshToken": owner.refresh}), 401)
        if want_g3:
            # Novo login (iat > tokenValidAfter) e entao mutacao da organizacao inativa.
            lr, lb = login(c, owner.payload["email"], owner.payload["password"])
            fresh = tokens_of(lb)[0] if lb else None
            if not fresh:
                self.record("G3", area, "Mutacao em tenant inativo -> 422", "login fresco",
                            lr.status_code, False, "login pos-desativacao falhou", force=True)
            else:
                rr = c.req("PUT", "/auth/me/tenant", token=fresh, tenant=owner.tenant,
                           json_body={"name": "Renamed While Inactive"})
                self.expect("G3", area, "Mutacao em tenant inativo -> 422", rr, 422)
        # cleanup: reativa o tenant para nao contaminar os demais probes
        c.req("PATCH", f"/sys-mgmt/v1/tenants/{owner.tenant}/toggle-active", token=admin_tok)

    # ------------------------------------------------------------------ Tier 2: SELF-UPDATE (validacao de documento)
    def probes_self_update(self) -> None:
        c = self.c
        area = "SELF-UPDATE"
        want_h1 = self._probe_wanted("H1", area, "T2")
        want_h2 = self._probe_wanted("H2", area, "T2")
        if not any((want_h1, want_h2)):
            return
        owner = Actor(c, "ACADEMIA")
        if not owner.ok:
            self.record("H0", area, "Precondicao: academia com tenant", "ok", owner.reg_status,
                        False, f"owner reg={owner.reg_status}", force=True)
            return
        if want_h1:
            r_bad = c.req("PUT", "/auth/me/academia", token=owner.access, tenant=owner.tenant,
                          json_body={"nomeFantasia": "Gym Probe", "cnpj": "123"})
            self.expect("H1", area, "Self-update com CNPJ invalido -> 422", r_bad, [422, 400], tier="T2")
        if want_h2:
            r_ok = c.req("PUT", "/auth/me/academia", token=owner.access, tenant=owner.tenant,
                         json_body={"nomeFantasia": "Gym Probe Atualizada", "cnpj": cnpj_valid()})
            self.expect("H2", area, "Self-update com CNPJ valido -> 200", r_ok, 200, tier="T2")

    # ------------------------------------------------------------------ Tier 2: FORGOT-PASSWORD RATE LIMIT
    def probes_forgot_rate_limit(self) -> None:
        c = self.c
        area = "FORGOT-RL"
        if not self._probe_wanted("I1", area, "T2"):
            return
        email = f"forgot_rl_{rnd(8)}@probe.test"
        statuses = []
        for _ in range(11):
            r = c.req("POST", "/auth/forgot-password", json_body={"email": email},
                      retry_on_429=False, retry_on_428=False)
            statuses.append(r.status_code)
        ok = statuses[:10] == [200] * 10 and statuses[10] == 428
        self.record("I1", area,
                    "11o forgot-password para o mesmo e-mail -> 428 (captcha por identidade)",
                    "200x10,428", ",".join(map(str, statuses)), ok, tier="T2")

    # ------------------------------------------------------------------ Tier 1 & 2: ISOLAMENTO / RBAC / ORACULO / MODELO / IDOR / ERROR-400
    def probes_isolation(self, A: Actor | None, B: Actor | None) -> None:
        c = self.c
        area = "ISOLAMENTO"

        want_e1 = self._probe_wanted("E1", area, "T1")
        want_e2 = self._probe_wanted("E2", "CPF/MODELO", "T1")
        want_e3_7 = any(self._probe_wanted(f"E{i}", area, "T1") for i in range(3, 8))
        want_e8_17 = any(self._probe_wanted(f"E{i}", area, "T1") for i in range(8, 18))
        want_e18_20 = any(self._probe_wanted(f"E{i}", "RBAC", "T1") for i in range(18, 21))
        want_e21 = self._probe_wanted("E21", "RBAC", "T2")
        want_e22 = self._probe_wanted("E22", "ORACULO", "T2")
        want_e23 = self._probe_wanted("E23", "MODELO", "T2")
        want_e24 = self._probe_wanted("E24", area, "T2")
        want_e25 = self._probe_wanted("E25", "IDOR", "T2")
        want_e26 = self._probe_wanted("E26", "ERROR-400", "T2")
        want_e27 = self._probe_wanted("E27", "IDOR", "T2")

        if not (A and A.ok and B and B.ok):
            self.record(
                "E0",
                area,
                "Precondicao: 2 academias com tenant",
                "ok",
                f"A={A.reg_status if A else None}/{A.tenant if A else None} B={B.reg_status if B else None}/{B.tenant if B else None}",
                False,
                force=True,
            )
            return

        cliente = {
            "fullName": "Aluno A",
            "email": f"{rnd()}@aluno.test",
            "phone": "11999990000",
            "cpf": cpf_valid(),
            "sexo": "MASCULINO",
            "dataNascimento": "1990-01-01",
            "academiaId": A.tenant,
            "avaliadorId": A.user_id,
        }
        cid = None
        if want_e1 or want_e3_7:
            r = c.req("POST", "/clientes", token=A.access, tenant=A.tenant, json_body=cliente)
            cid = body_dict(r).get("id")
            if want_e1:
                self.record(
                    "E1",
                    area,
                    "Precondicao: A cria cliente no proprio tenant",
                    "201",
                    r.status_code,
                    r.status_code in (200, 201),
                    "" if cid else (r.text or "")[:160],
                )

        if want_e2:
            no_cpf = dict(cliente, email=f"{rnd()}@aluno.test")
            no_cpf.pop("cpf")
            self.expect("E2", "CPF/MODELO", "Cliente sem CPF deve ser rejeitado", c.req("POST", "/clientes", token=A.access, tenant=A.tenant, json_body=no_cpf), 400)

        if want_e3_7:
            if cid:
                if self._probe_wanted("E3", area, "T1"):
                    self.expect("E3", area, "B (header do proprio tenant) le cliente de A -> 403/404", c.req("GET", f"/clientes/{cid}", token=B.access, tenant=B.tenant), [403, 404])
                if self._probe_wanted("E4", area, "T1"):
                    self.expect("E4", area, "B forjando X-Academia-Id de A -> 403", c.req("GET", f"/clientes/{cid}", token=B.access, tenant=A.tenant), [403, 404])
                if self._probe_wanted("E5", area, "T1"):
                    self.expect("E5", area, "B sem header le cliente de A -> 403/404", c.req("GET", f"/clientes/{cid}", token=B.access), [400, 403, 404])
                if self._probe_wanted("E6", area, "T1"):
                    self.expect(
                        "E6",
                        area,
                        "B altera cliente de A -> 403/404",
                        c.req("PUT", f"/clientes/{cid}", token=B.access, tenant=B.tenant, json_body=dict(cliente, fullName="hacked")),
                        [403, 404],
                    )
                if self._probe_wanted("E7", area, "T1"):
                    self.expect("E7", area, "B lista avaliacoes do cliente de A -> 403/404", c.req("GET", f"/clientes/{cid}/avaliacoes", token=B.access, tenant=B.tenant), [403, 404])
            else:
                for eid in ("E3", "E4", "E5", "E6", "E7"):
                    if self._probe_wanted(eid, area, "T1"):
                        self.skip(eid, area, f"Isolamento cliente {eid}", "403/404", "E1 falhou ao criar cid")

        if want_e8_17:
            if self._probe_wanted("E8", area, "T1"):
                self.expect("E8", area, "B lista clientes por-academia de A -> 403", c.req("GET", f"/clientes/por-academia/{A.tenant}", token=B.access, tenant=B.tenant), [403, 404])
            if self._probe_wanted("E9", area, "T1"):
                self.expect("E9", area, "B le tenant A -> 403/404", c.req("GET", f"/tenants/{A.tenant}", token=B.access, tenant=B.tenant), [403, 404])
            if self._probe_wanted("E10", area, "T1"):
                self.expect("E10", area, "B altera tenant A -> 403/404", c.req("PUT", f"/tenants/{A.tenant}", token=B.access, tenant=B.tenant, json_body={"name": "pwned"}), [403, 404])
            if self._probe_wanted("E11", area, "T1"):
                self.expect("E11", area, "B adiciona a si mesmo como membro de A -> 403/404", c.req("POST", f"/tenants/{A.tenant}/members/{B.user_id}", token=B.access, tenant=B.tenant), [403, 404])
            if self._probe_wanted("E12", area, "T1"):
                self.expect("E12", area, "B cria convite no tenant A -> 403/404", c.req("POST", f"/tenants/{A.tenant}/invites", token=B.access, tenant=B.tenant, json_body={"maxUses": 5}), [403, 404])
            if self._probe_wanted("E13", area, "T1"):
                self.expect(
                    "E13",
                    area,
                    "B cria usuario com role no tenant A -> 403",
                    c.req(
                        "POST",
                        "/users",
                        token=B.access,
                        tenant=B.tenant,
                        json_body={
                            "userName": f"x_{rnd()}",
                            "email": f"{rnd()}@x.test",
                            "password": "Str0ng!Pass",
                            "cpf": cpf_valid(),
                            "academiaRoles": {A.tenant: ["role_admin"]},
                        },
                    ),
                    [400, 403],
                )
            if self._probe_wanted("E14", area, "T1"):
                self.expect(
                    "E14",
                    area,
                    "B compra plano para tenant A -> 403/404",
                    c.req("POST", f"/tenants/{A.tenant}/purchase-plan", token=B.access, tenant=B.tenant, json_body={"planKey": "academia_pro"}),
                    [400, 403, 404],
                )
            if self._probe_wanted("E15", area, "T1"):
                self.expect("E15", area, "B deleta tenant A -> 403/404", c.req("DELETE", f"/tenants/{A.tenant}", token=B.access, tenant=B.tenant), [403, 404])
            if self._probe_wanted("E16", area, "T1"):
                self.expect("E16", area, "B le academia A via /academias -> 403/404", c.req("GET", f"/academias/{A.tenant}", token=B.access, tenant=B.tenant), [403, 404])
            if self._probe_wanted("E17", area, "T1"):
                self.expect("E17", area, "B le tenants by-owner de A -> 403/404", c.req("GET", f"/tenants/by-owner/{A.user_id}", token=B.access, tenant=B.tenant), [403, 404])

        # RBAC
        if want_e18_20:
            if self._probe_wanted("E18", "RBAC", "T1"):
                self.expect("E18", "RBAC", "Owner de academia acessa sys-mgmt -> 403/404", c.req("GET", "/sys-mgmt/v1/users", token=A.access, tenant=A.tenant), [403, 404])
            if self._probe_wanted("E19", "RBAC", "T1"):
                self.expect("E19", "RBAC", "Owner de academia acessa /admin/users -> 403/404", c.req("GET", "/admin/users", token=A.access, tenant=A.tenant), [403, 404])
            if self._probe_wanted("E20", "RBAC", "T1"):
                self.expect(
                    "E20",
                    "RBAC",
                    "Owner cria plano (SUPER_ADMIN only) -> 403",
                    c.req(
                        "POST",
                        "/plans",
                        token=A.access,
                        tenant=A.tenant,
                        json_body={
                            "id": f"p_{rnd()}",
                            "name": "x",
                            "targetType": "ACADEMIA",
                            "priceCents": 0,
                            "durationDays": 30,
                            "active": True,
                            "grants": {"clientes": 99999},
                        },
                    ),
                    [403, 404],
                )

        # E21: includes super_admin_role + invite escalation
        if want_e21:
            escalated = None
            for role in ("SUPER_ADMIN", "role_super_admin", "ROLE_SUPER_ADMIN", "super_admin_role"):
                r_esc = c.req(
                    "POST",
                    "/users",
                    token=A.access,
                    tenant=A.tenant,
                    json_body={
                        "userName": f"esc_{rnd()}",
                        "email": f"{rnd()}@esc.test",
                        "password": "Str0ng!Pass",
                        "cpf": cpf_valid(),
                        "academiaRoles": {A.tenant: [role]},
                    },
                )
                if r_esc.status_code in (200, 201):
                    escalated = f"POST /users role='{role}' -> {r_esc.status_code}"
                    break
            if not escalated:
                r_inv_esc = c.req(
                    "POST",
                    f"/tenants/{A.tenant}/invites",
                    token=A.access,
                    tenant=A.tenant,
                    json_body={"roleId": "super_admin_role", "maxUses": 1},
                )
                if r_inv_esc.status_code in (200, 201):
                    escalated = f"POST /invites super_admin_role -> {r_inv_esc.status_code}"
            self.record(
                "E21",
                "RBAC",
                "Owner nao consegue criar usuario nem convite com super_admin_role",
                "400/403",
                "escalated" if escalated else "bloqueado",
                escalated is None,
                note=escalated or "",
                tier="T2",
            )

        # E22: Price calculation oracle with real priceId
        if want_e22:
            prices_r = c.req("GET", "/prices/plan/personal_starter")
            prices_b = body(prices_r)
            if isinstance(prices_b, dict) and isinstance(prices_b.get("content"), list):
                prices_b = prices_b["content"]
            price_id = "price_personal_starter_mensal"
            if isinstance(prices_b, list) and prices_b and isinstance(prices_b[0], dict) and prices_b[0].get("id"):
                price_id = prices_b[0]["id"]
            r_exist = c.req("POST", f"/prices/{price_id}/calculate", params={"tenantId": A.tenant})
            r_fake = c.req("POST", f"/prices/{price_id}/calculate", params={"tenantId": str(uuid.uuid4())})
            b_exist = body(r_exist)
            b_fake = body(r_fake)
            if isinstance(b_exist, dict) and isinstance(b_fake, dict):
                b_exist = {k: v for k, v in b_exist.items() if k != "timestamp"}
                b_fake = {k: v for k, v in b_fake.items() if k != "timestamp"}
                same = r_exist.status_code == r_fake.status_code and b_exist == b_fake
            else:
                same = r_exist.status_code == r_fake.status_code and r_exist.text == r_fake.text
            self.record(
                "E22",
                "ORACULO",
                f"Calculo de preco anonimo ({price_id}) nao revela se tenant existe",
                "respostas iguais",
                f"{r_exist.status_code}/{r_fake.status_code}",
                same,
                note="" if same else f"exist={r_exist.text[:100]} fake={r_fake.text[:100]}",
                tier="T2",
            )

        # E23: Type switch via /auth/me/tenant with valid name + non-None assertion
        if want_e23:
            r_e23 = c.req(
                "PUT",
                "/auth/me/tenant",
                token=A.access,
                tenant=A.tenant,
                json_body={"name": "Gym Updated", "type": "PERSONAL_AUTONOMO"},
            )
            after_type = body_dict(c.req("GET", "/auth/me/tenant", token=A.access, tenant=A.tenant)).get("type")
            ok_e23 = r_e23.status_code in (400, 403, 422) and after_type == "ACADEMIA"
            self.record(
                "E23",
                "MODELO",
                "Academia nao vira PERSONAL via /auth/me/tenant (com name) e mantem type=ACADEMIA",
                "400/403/422+ACADEMIA",
                f"{r_e23.status_code} type={after_type}",
                ok_e23,
                tier="T2",
            )

        # E24: Cross-tenant authority bypass (A is admin in A, joins B as role_evaluator, uses X-Academia-Id: A against B)
        if want_e24:
            inv_b = c.req(
                "POST",
                f"/tenants/{B.tenant}/invites",
                token=B.access,
                tenant=B.tenant,
                json_body={"roleId": "role_evaluator", "maxUses": 1},
            )
            inv_b_code = body_dict(inv_b).get("code")
            if inv_b.status_code in (200, 201) and inv_b_code:
                join_b = c.req("POST", "/onboarding/join", token=A.access, json_body={"code": inv_b_code})
                dual_tok, _ = tokens_of(nested_dict(body_dict(join_b), "auth"))
                if join_b.status_code != 200 or not dual_tok:
                    self.record(
                        "E24",
                        area,
                        "Bypass cross-tenant: admin em A / evaluator em B nao usa X-Academia-Id=A em B -> 403",
                        "403/403/403/403",
                        f"join_b={join_b.status_code},tok={bool(dual_tok)}",
                        False,
                        note=f"join_b={join_b.status_code}, tok={bool(dual_tok)}",
                        tier="T2",
                    )
                else:
                    r_put_b = c.req("PUT", f"/tenants/{B.tenant}", token=dual_tok, tenant=A.tenant, json_body={"name": "Pwned B"})
                    r_inv_b2 = c.req("POST", f"/tenants/{B.tenant}/invites", token=dual_tok, tenant=A.tenant, json_body={"maxUses": 1})
                    r_usr_b = c.req(
                        "POST",
                        "/users",
                        token=dual_tok,
                        tenant=A.tenant,
                        json_body={
                            "userName": f"e24_{rnd()}",
                            "email": f"e24_{rnd()}@probe.test",
                            "password": "Str0ng!Pass",
                            "cpf": cpf_valid(),
                            "academiaRoles": {B.tenant: ["role_evaluator"]},
                        },
                    )
                    r_lst_b = c.req("GET", f"/clientes/por-academia/{B.tenant}", token=dual_tok, tenant=A.tenant)
                    ok_e24 = all(r_x.status_code == 403 for r_x in (r_put_b, r_inv_b2, r_usr_b, r_lst_b))
                    self.record(
                        "E24",
                        area,
                        "Bypass cross-tenant: admin em A / evaluator em B nao usa X-Academia-Id=A em B -> 403",
                        "403/403/403/403",
                        f"{r_put_b.status_code}/{r_inv_b2.status_code}/{r_usr_b.status_code}/{r_lst_b.status_code}",
                        ok_e24,
                        tier="T2",
                    )
            else:
                self.record(
                    "E24",
                    area,
                    "Bypass cross-tenant: admin em A / evaluator em B nao usa X-Academia-Id=A em B -> 403",
                    "403/403/403/403",
                    f"inv_b={inv_b.status_code}",
                    False,
                    note=f"Convite em B falhou ({inv_b.status_code})",
                    tier="T2",
                )

        # E25: PreAvaliacaoService IDOR
        cid_a_imc = None
        if want_e25:
            cid_imc_r = c.req(
                "POST",
                "/clientes/com-imc",
                token=A.access,
                tenant=A.tenant,
                json_body={
                    "fullName": "Aluno PreEval",
                    "email": f"preeval_{rnd()}@probe.test",
                    "phone": "11999990000",
                    "cpf": cpf_valid(),
                    "dataNascimento": "1990-01-01",
                    "sexo": "MASCULINO",
                    "academiaId": A.tenant,
                    "avaliadorId": A.user_id,
                    "pesoGramas": 75000,
                    "alturaCm": 175,
                },
            )
            cid_a_imc = nested_dict(body_dict(cid_imc_r), "cliente").get("id") or cid
            if cid_a_imc:
                r_e25_b = c.req("GET", f"/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/{cid_a_imc}", token=B.access, tenant=B.tenant)
                self.expect("E25", "IDOR", "PreAvaliacaoService IDOR: B nao acessa dados pre-avaliacao de cid_A -> 403/404", r_e25_b, [403, 404], tier="T2")
            else:
                self.skip("E25", "IDOR", "PreAvaliacaoService IDOR", "403/404", "Nenhum cid_A disponivel", tier="T2")

        # E26: GET /avaliacoes/hub without userId -> 400 problem+json (not 500) + 405 check
        if want_e26:
            r_hub = c.req("GET", "/avaliacoes/hub", token=A.access, tenant=A.tenant)
            r_405 = c.req("DELETE", "/auth/me", token=A.access, tenant=A.tenant)
            reasons_hub = self._check_problem(r_hub, 400)
            reasons_405 = self._check_problem(r_405, 405)
            reasons = [f"hub: {m}" for m in reasons_hub] + [f"405: {m}" for m in reasons_405]
            self.record(
                "E26",
                "ERROR-400",
                "GET /avaliacoes/hub sem userId -> 400 problem+json (nao 500) + DELETE /auth/me -> 405",
                "400+rfc7807/405",
                f"hub={r_hub.status_code},del={r_405.status_code}",
                len(reasons) == 0,
                note="; ".join(reasons),
                tier="T2",
            )

        # E27: Cross-tenant POST /avaliacoes/imc, /vo2max, /funcional with cid_A or foreign avaliador_id
        if want_e27:
            target_cid = cid_a_imc or cid
            if not target_cid:
                r_local = c.req(
                    "POST",
                    "/clientes",
                    token=A.access,
                    tenant=A.tenant,
                    json_body=dict(cliente, email=f"e27_{rnd()}@aluno.test", cpf=cpf_valid()),
                )
                target_cid = body_dict(r_local).get("id")
            if target_cid:
                r_ev_imc = c.req(
                    "POST",
                    "/avaliacoes/imc",
                    token=B.access,
                    tenant=B.tenant,
                    json_body={
                        "cliente_id": target_cid,
                        "protocolo_id": "protocolo_imc_oms",
                        "avaliador_id": B.user_id,
                        "peso_gramas": 75000,
                        "altura_cm": 175,
                    },
                )
                r_ev_vo2 = c.req(
                    "POST",
                    "/avaliacoes/vo2max",
                    token=B.access,
                    tenant=B.tenant,
                    json_body={
                        "cliente_id": target_cid,
                        "protocolo_id": "protocolo_vo2max_cooper",
                        "avaliador_id": B.user_id,
                        "resultado": 2400.0,
                    },
                )
                r_ev_fun = c.req(
                    "POST",
                    "/avaliacoes/funcional",
                    token=B.access,
                    tenant=B.tenant,
                    json_body={
                        "cliente_id": target_cid,
                        "protocolo_id": "protocolo_avaliacao_funcional_idoso",
                        "avaliador_id": B.user_id,
                        "testes": [{"teste": "SENTAR_LEVANTAR_30S", "valor": 12.0}],
                    },
                )
                r_ev_for = c.req(
                    "POST",
                    "/avaliacoes/imc",
                    token=A.access,
                    tenant=A.tenant,
                    json_body={
                        "cliente_id": target_cid,
                        "protocolo_id": "protocolo_imc_oms",
                        "avaliador_id": B.user_id,
                        "peso_gramas": 75000,
                        "altura_cm": 175,
                    },
                )
                allowed = {400, 403, 404, 422}
                ok_e27 = all(rx.status_code in allowed for rx in (r_ev_imc, r_ev_vo2, r_ev_fun, r_ev_for))
                self.record(
                    "E27",
                    "IDOR",
                    "Avaliacoes cross-tenant (cid_A ou avaliador estrangeiro) bloqueadas",
                    "400/403/404/422",
                    f"{r_ev_imc.status_code}/{r_ev_vo2.status_code}/{r_ev_fun.status_code}/{r_ev_for.status_code}",
                    ok_e27,
                    tier="T2",
                )
            else:
                self.skip("E27", "IDOR", "Avaliacoes cross-tenant", "403/404", "Nenhum cid_A disponivel", tier="T2")

    # ------------------------------------------------------------------ Tier 1 & 2: PERSONAL / ACADEMIA
    def probes_personal_vs_academia(self) -> None:
        c = self.c
        area = "PERSONAL/ACAD"
        P = Actor(c, "PERSONAL")
        if not P.ok:
            self.record("F0", area, "Precondicao: personal com tenant", "ok", f"{P.reg_status}/{P.tenant}", False, force=True)
            return

        if self._probe_wanted("F1", area, "T1"):
            t = body_dict(c.req("GET", "/auth/me/tenant", token=P.access, tenant=P.tenant))
            self.record("F1", area, "Personal autonomo tem tipo PERSONAL_AUTONOMO", "PERSONAL_AUTONOMO", t.get("type"), t.get("type") == "PERSONAL_AUTONOMO")

        if self._probe_wanted("F2", area, "T1"):
            r_f2 = c.req("POST", f"/tenants/{P.tenant}/invites", token=P.access, tenant=P.tenant, json_body={"maxUses": 5})
            self.expect_problem("F2", area, "Personal autonomo nao pode convidar equipe (seat=1) -> 422", r_f2, 422, tier="T1")

        if self._probe_wanted("F3", area, "T1"):
            r_f3 = c.req("GET", "/auth/me/academia", token=P.access, tenant=P.tenant)
            self.expect("F3", area, "/me/academia para personal retorna 200 ou 404 (nunca 401/429/500)", r_f3, [200, 404])

        # F4: POST /users targeting PERSONAL_AUTONOMO -> 422
        if self._probe_wanted("F4", area, "T2"):
            r_f4 = c.req(
                "POST",
                "/users",
                token=P.access,
                tenant=P.tenant,
                json_body={
                    "userName": f"f4_{rnd()}",
                    "email": f"f4_{rnd()}@probe.test",
                    "password": "Str0ng!Pass",
                    "cpf": cpf_valid(),
                    "academiaRoles": {P.tenant: ["role_evaluator"]},
                },
            )
            self.expect_problem("F4", area, "POST /users em tenant PERSONAL_AUTONOMO bloqueado -> 422", r_f4, 422, tier="T2")

        # F5: POST /tenants/{P}/members/{uid} -> 422
        if self._probe_wanted("F5", area, "T2"):
            other = Actor(c, "PERSONAL")
            if other.user_id:
                r_f5 = c.req("POST", f"/tenants/{P.tenant}/members/{other.user_id}", token=P.access, tenant=P.tenant)
                self.expect_problem("F5", area, "POST /tenants/{P}/members/{uid} bloqueado -> 422", r_f5, 422, tier="T2")
            else:
                self.record("F5", area, "POST /tenants/{P}/members/{uid} bloqueado -> 422", "422+rfc7807", other.reg_status, False, "Actor other falhou", tier="T2")

        # F6: Beta 5-seat limit enforcement via /onboarding/join
        if self._probe_wanted("F6", area, "T2"):
            acad_f6 = Actor(c, "ACADEMIA")
            if acad_f6.ok:
                inv_r = c.req(
                    "POST",
                    f"/tenants/{acad_f6.tenant}/invites",
                    token=acad_f6.access,
                    tenant=acad_f6.tenant,
                    json_body={"roleId": "role_evaluator", "maxUses": 6},
                )
                inv_code = body_dict(inv_r).get("code")
                if inv_r.status_code in (200, 201) and inv_code:
                    join_statuses = []
                    for _ in range(5):
                        cand = Actor(c, "PERSONAL")
                        if not cand.access:
                            join_statuses.append(-1)
                            continue
                        jr = c.req("POST", "/onboarding/join", token=cand.access, json_body={"code": inv_code})
                        join_statuses.append(jr.status_code)
                    ok_f6 = len(join_statuses) == 5 and all(s == 200 for s in join_statuses[:4]) and join_statuses[4] in (409, 422)
                    self.record(
                        "F6",
                        area,
                        "Limite de 5 seats no plano beta: 4 joins ok (seats 2..5), 6o seat bloqueado (422/409)",
                        "4x200 + 422/409",
                        "/".join(map(str, join_statuses)),
                        ok_f6,
                        tier="T2",
                    )
                else:
                    self.skip("F6", area, "Limite de 5 seats no beta", "422/409", f"Convite falhou ({inv_r.status_code})", tier="T2")
            else:
                self.skip("F6", area, "Limite de 5 seats no beta", "422/409", "Actor acad_f6 falhou", tier="T2")

        # F7: PUT /tenants/{P} & PUT /auth/me/tenant immutable TenantType
        if self._probe_wanted("F7", area, "T2"):
            r_f7_t = c.req(
                "PUT",
                f"/tenants/{P.tenant}",
                token=P.access,
                tenant=P.tenant,
                json_body={"name": "Personal Tentando Virar Gym", "type": "ACADEMIA"},
            )
            r_f7_me = c.req(
                "PUT",
                "/auth/me/tenant",
                token=P.access,
                tenant=P.tenant,
                json_body={"name": "Personal Tentando Virar Gym", "type": "ACADEMIA"},
            )
            after_f7 = body_dict(c.req("GET", "/auth/me/tenant", token=P.access, tenant=P.tenant)).get("type")
            ok_f7 = r_f7_t.status_code in (400, 422) and r_f7_me.status_code in (400, 422) and after_f7 == "PERSONAL_AUTONOMO"
            self.record(
                "F7",
                area,
                "TenantType imutavel via PUT /tenants/{P} e PUT /auth/me/tenant -> 422/400",
                "422/422+PERSONAL",
                f"{r_f7_t.status_code}/{r_f7_me.status_code} type={after_f7}",
                ok_f7,
                tier="T2",
            )

    # ------------------------------------------------------------------ Tier 3: PAIRWISE
    def probes_tier3(self, acad_a: Actor | None, acad_b: Actor | None, admin_tok: str | None) -> None:
        c = self.c
        area = "PAIRWISE"

        # T3-01: Expired & logged-out JWT + foreign X-Academia-Id -> 401 (never 403)
        if self._probe_wanted("T3-01", area, "T3"):
            foreign_t = acad_b.tenant if acad_b and acad_b.tenant else "foreign-t"
            u_lo = Actor(c, "ACADEMIA")
            r_lo = None
            if u_lo.ok:
                c.req("POST", "/auth/logout", token=u_lo.access, json_body={"refreshToken": u_lo.refresh})
                r_lo = c.req("GET", "/clientes", token=u_lo.access, tenant=foreign_t)
            if not u_lo.ok or r_lo is None or r_lo.status_code != 401:
                self.record(
                    "T3-01",
                    area,
                    "JWT expirado ou revogado + X-Academia-Id estrangeiro -> 401 (nunca 403)",
                    "401/401",
                    f"lo={r_lo.status_code if r_lo else u_lo.reg_status}",
                    False,
                    note="Logout JWT check falhou",
                    tier="T3",
                )
            elif not self.jwt_secret:
                self.skip(
                    "T3-01",
                    area,
                    "JWT expirado ou revogado + X-Academia-Id estrangeiro -> 401 (nunca 403)",
                    "401/401",
                    "Logout->401 OK; requer --jwt-secret para JWT expirado",
                    tier="T3",
                )
            else:
                exp_jwt = forge_jwt(
                    self.jwt_secret,
                    sub="t301@probe.test",
                    user_id="t301-uid",
                    exp=int(time.time()) - 300,
                    iat=int(time.time()) - 600,
                )
                r_exp = c.req("GET", "/clientes", token=exp_jwt, tenant=foreign_t)
                ok_t3_01 = r_exp.status_code == 401 and r_lo.status_code == 401
                self.record(
                    "T3-01",
                    area,
                    "JWT expirado ou revogado + X-Academia-Id estrangeiro -> 401 (nunca 403)",
                    "401/401",
                    f"{r_exp.status_code}/{r_lo.status_code}",
                    ok_t3_01,
                    tier="T3",
                )

        # T3-02: /auth/refresh with stale X-Academia-Id -> 200
        if self._probe_wanted("T3-02", area, "T3"):
            u_rf = Actor(c, "PERSONAL")
            if u_rf.refresh:
                r_t302 = c.req("POST", "/auth/refresh", tenant="stale-academia-id-" + rnd(), json_body={"refreshToken": u_rf.refresh})
                self.expect("T3-02", area, "/auth/refresh tolera X-Academia-Id obsoleto -> 200", r_t302, 200, tier="T3")
            else:
                self.skip("T3-02", area, "/auth/refresh tolera X-Academia-Id obsoleto", 200, "Actor falhou", tier="T3")

        # T3-03: DELETE /tenants/{id}/members/{uid} -> immediate 403 vs deactivation -> immediate 401
        if self._probe_wanted("T3-03", area, "T3"):
            if acad_a and acad_a.ok:
                inv = c.req(
                    "POST",
                    f"/tenants/{acad_a.tenant}/invites",
                    token=acad_a.access,
                    tenant=acad_a.tenant,
                    json_body={"roleId": "role_evaluator", "maxUses": 2},
                )
                code = body_dict(inv).get("code")
                m1 = Actor(c, "PERSONAL")
                m2 = Actor(c, "PERSONAL")
                if inv.status_code in (200, 201) and code and m1.access and m2.access and admin_tok:
                    j1 = c.req("POST", "/onboarding/join", token=m1.access, json_body={"code": code})
                    j2 = c.req("POST", "/onboarding/join", token=m2.access, json_body={"code": code})
                    tok1, _ = tokens_of(nested_dict(body_dict(j1), "auth"))
                    tok2, _ = tokens_of(nested_dict(body_dict(j2), "auth"))
                    if j1.status_code != 200 or j2.status_code != 200 or not tok1 or not tok2:
                        self.record(
                            "T3-03",
                            area,
                            "Remocao de membro -> 403 imediato vs desativacao -> 401 imediato",
                            "403/401",
                            f"j1={j1.status_code},j2={j2.status_code}",
                            False,
                            note=f"join falhou: j1={j1.status_code} tok1={bool(tok1)}, j2={j2.status_code} tok2={bool(tok2)}",
                            tier="T3",
                        )
                    else:
                        w1 = c.req("GET", "/clientes", token=tok1, tenant=acad_a.tenant)
                        w2 = c.req("GET", "/clientes", token=tok2, tenant=acad_a.tenant)
                        if w1.status_code != 200 or w2.status_code != 200:
                            self.record(
                                "T3-03",
                                area,
                                "Remocao de membro -> 403 imediato vs desativacao -> 401 imediato",
                                "403/401",
                                f"w1={w1.status_code},w2={w2.status_code}",
                                False,
                                note=f"warmup falhou: w1={w1.status_code}, w2={w2.status_code}",
                                tier="T3",
                            )
                        else:
                            r_del = c.req("DELETE", f"/tenants/{acad_a.tenant}/members/{m1.user_id}", token=acad_a.access, tenant=acad_a.tenant)
                            r_m1_after = c.req("GET", "/clientes", token=tok1, tenant=acad_a.tenant)
                            r_deact = c.req("PATCH", f"/sys-mgmt/v1/users/{m2.user_id}/toggle-active", token=admin_tok)
                            r_m2_after = c.req("GET", "/clientes", token=tok2, tenant=acad_a.tenant)
                            ok_t303 = (
                                r_del.status_code in (200, 204)
                                and r_m1_after.status_code == 403
                                and r_deact.status_code in (200, 204)
                                and r_m2_after.status_code == 401
                            )
                            self.record(
                                "T3-03",
                                area,
                                "Remocao de membro -> 403 imediato vs desativacao -> 401 imediato",
                                "403/401",
                                f"m1={r_m1_after.status_code},m2={r_m2_after.status_code}",
                                ok_t303,
                                tier="T3",
                            )
                else:
                    self.record(
                        "T3-03",
                        area,
                        "Remocao de membro -> 403 imediato vs desativacao -> 401 imediato",
                        "403/401",
                        f"inv={inv.status_code},adm={bool(admin_tok)}",
                        False,
                        note="Precondicao convite/atores/admin falhou",
                        tier="T3",
                    )
            else:
                self.record("T3-03", area, "Remocao vs desativacao cache eviction", "403/401", "no_acad_a", False, "Actor A indisponivel", tier="T3")

        # T3-04: Formatted CPF reg -> blank reject -> pw change revokes JWT+RT -> relogin shows 11 digits
        if self._probe_wanted("T3-04", area, "T3"):
            raw_cpf = cpf_valid()
            r_reg, p_reg = register(c, "PERSONAL", cpf=fmt_cpf(raw_cpf))
            tok_304, rt_304 = tokens_of(body(r_reg))
            if tok_304 and rt_304:
                r_blank = c.req("PATCH", "/auth/me", token=tok_304, json_body={"cpf": ""})
                self._sleep_for_iat(1.15)
                new_pw = "T304!Pass9"
                r_pw = c.req(
                    "PUT",
                    "/auth/me/password",
                    token=tok_304,
                    json_body={"currentPassword": p_reg["password"], "newPassword": new_pw, "oldPassword": p_reg["password"]},
                )
                r_jwt_dead = c.req("GET", "/auth/me", token=tok_304)
                r_rt_dead = c.req("POST", "/auth/refresh", json_body={"refreshToken": rt_304})
                r_relog, relog_b = login(c, p_reg["email"], new_pw)
                relog_tok, _ = tokens_of(relog_b)
                r_me_304 = c.req("GET", "/auth/me", token=relog_tok) if relog_tok else _Resp(-1, "", {})
                cpf_after = body_dict(r_me_304).get("cpf") if r_me_304.status_code == 200 else None
                ok_t304 = (
                    r_blank.status_code == 400
                    and r_pw.status_code in (200, 204)
                    and r_jwt_dead.status_code == 401
                    and r_rt_dead.status_code == 401
                    and r_relog.status_code == 200
                    and r_me_304.status_code == 200
                    and cpf_after == raw_cpf
                )
                self.record(
                    "T3-04",
                    area,
                    "CPF formatado -> rejeita '' -> troca senha revoga JWT+RT -> relogin retorna 11 digitos",
                    "400/204/401/401/11d",
                    f"{r_blank.status_code}/{r_pw.status_code}/{r_jwt_dead.status_code}/{r_rt_dead.status_code}/cpf={cpf_after}",
                    ok_t304,
                    tier="T3",
                )
            else:
                self.skip("T3-04", area, "CPF + password change lifecycle", "400/204/401", "Registro falhou", tier="T3")

        # T3-05: Client CPF per-academia vs User CPF global
        if self._probe_wanted("T3-05", area, "T3"):
            if acad_a and acad_a.ok and acad_b and acad_b.ok:
                shared_cpf = cpf_valid()
                cli_payload_a = {
                    "fullName": "Pairwise A",
                    "email": f"pw_a_{rnd()}@probe.test",
                    "phone": "11999990000",
                    "cpf": fmt_cpf(shared_cpf),
                    "dataNascimento": "1991-01-01",
                    "sexo": "MASCULINO",
                    "academiaId": acad_a.tenant,
                    "avaliadorId": acad_a.user_id,
                }
                r_ca1 = c.req("POST", "/clientes", token=acad_a.access, tenant=acad_a.tenant, json_body=cli_payload_a)
                r_ca2 = c.req("POST", "/clientes", token=acad_a.access, tenant=acad_a.tenant, json_body=dict(cli_payload_a, email=f"pw_a2_{rnd()}@probe.test", cpf=shared_cpf))
                r_cb1 = c.req(
                    "POST",
                    "/clientes",
                    token=acad_b.access,
                    tenant=acad_b.tenant,
                    json_body=dict(cli_payload_a, email=f"pw_b_{rnd()}@probe.test", academiaId=acad_b.tenant, avaliadorId=acad_b.user_id),
                )
                r_u_glob = c.req(
                    "POST",
                    "/users",
                    token=acad_b.access,
                    tenant=acad_b.tenant,
                    json_body={
                        "userName": f"pw_u_{rnd()}",
                        "email": f"pw_u_{rnd()}@probe.test",
                        "password": "Str0ng!Pass",
                        "cpf": fmt_cpf(acad_a.payload["cpf"]),
                        "academiaRoles": {acad_b.tenant: ["role_evaluator"]},
                    },
                )
                ok_t305 = (
                    r_ca1.status_code in (200, 201)
                    and r_ca2.status_code == 409
                    and r_cb1.status_code in (200, 201)
                    and r_u_glob.status_code == 409
                )
                self.record(
                    "T3-05",
                    area,
                    "CPF cliente por academia (409 mesma, 201 outra) vs CPF usuario global (409)",
                    "201/409/201/409",
                    f"{r_ca1.status_code}/{r_ca2.status_code}/{r_cb1.status_code}/{r_u_glob.status_code}",
                    ok_t305,
                    tier="T3",
                )
            else:
                self.skip("T3-05", area, "CPF scope cliente vs usuario", "201/409/201/409", "Actors A/B indisponiveis", tier="T3")

    # ------------------------------------------------------------------ Tier 4: WORKFLOWS
    def probes_tier4(self) -> None:
        c = self.c
        area = "WORKFLOW"

        # T4-J1: ACADEMIA onboard -> invite/join -> /clientes/com-imc -> /dados-pre-avaliacao -> /avaliacoes/vo2max -> history
        if self._probe_wanted("T4-J1", area, "T4"):
            r_own, _ = register(c, kind="NONE")
            own_tok, _ = tokens_of(body(r_own))
            if not own_tok:
                self.record("T4-J1", area, "Jornada ACADEMIA completa (precondicao registro)", "201", r_own.status_code, False, tier="T4")
            else:
                r_onb = c.req(
                    "POST",
                    "/onboarding/academia",
                    token=own_tok,
                    json_body={
                        "name": f"Jornada Gym {rnd()}",
                        "documentNumber": cnpj_valid(),
                        "telefone": "11999990000",
                    },
                )
                onb_b = body_dict(r_onb)
                acad_id = nested_dict(onb_b, "tenant").get("id")
                acad_tok = tokens_of(nested_dict(onb_b, "auth"))[0] or own_tok
                r_inv = c.req(
                    "POST",
                    f"/tenants/{acad_id}/invites",
                    token=acad_tok,
                    tenant=acad_id,
                    json_body={"roleId": "role_evaluator", "maxUses": 1},
                ) if acad_id else _Resp(-1, "", {})
                inv_code = body_dict(r_inv).get("code")
                eval_r, _ = register(c, kind="NONE")
                eval_b = body_dict(eval_r)
                eval_tok, _ = tokens_of(eval_b)
                eval_uid = eval_b.get("userId") or eval_b.get("id")
                r_join = c.req("POST", "/onboarding/join", token=eval_tok, json_body={"code": inv_code}) if (eval_tok and inv_code) else _Resp(-1, "", {})
                eval_fresh_tok = tokens_of(nested_dict(body_dict(r_join), "auth"))[0] or eval_tok
                r_cimc = c.req(
                    "POST",
                    "/clientes/com-imc",
                    token=acad_tok,
                    tenant=acad_id,
                    json_body={
                        "fullName": "Atleta Jornada",
                        "email": f"j1_{rnd()}@probe.test",
                        "phone": "11988887777",
                        "cpf": fmt_cpf(cpf_valid()),
                        "dataNascimento": "1985-04-10",
                        "sexo": "MASCULINO",
                        "academiaId": acad_id,
                        "avaliadorId": eval_uid,
                        "pesoGramas": 75000,
                        "alturaCm": 175,
                    },
                ) if (acad_id and eval_uid) else _Resp(-1, "", {})
                cid_j1 = nested_dict(body_dict(r_cimc), "cliente").get("id")
                r_pre = c.req("GET", f"/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/{cid_j1}", token=eval_fresh_tok, tenant=acad_id) if cid_j1 else _Resp(-1, "", {})
                r_vo2 = c.req(
                    "POST",
                    "/avaliacoes/vo2max",
                    token=eval_fresh_tok,
                    tenant=acad_id,
                    json_body={
                        "cliente_id": cid_j1,
                        "protocolo_id": "protocolo_vo2max_cooper",
                        "avaliador_id": eval_uid,
                        "resultado": 2500.0,
                    },
                ) if cid_j1 else _Resp(-1, "", {})
                r_hist = c.req("GET", f"/clientes/{cid_j1}/avaliacoes", token=eval_fresh_tok, tenant=acad_id) if cid_j1 else _Resp(-1, "", {})
                hist_b = body(r_hist)
                if isinstance(hist_b, dict) and isinstance(hist_b.get("content"), list):
                    hist_b = hist_b["content"]
                ok_j1 = (
                    r_onb.status_code in (200, 201)
                    and r_inv.status_code in (200, 201)
                    and r_join.status_code == 200
                    and r_cimc.status_code in (200, 201)
                    and r_pre.status_code == 200
                    and r_vo2.status_code == 200
                    and r_hist.status_code == 200
                    and isinstance(hist_b, list)
                    and len(hist_b) >= 2
                )
                self.record(
                    "T4-J1",
                    area,
                    "Jornada ACADEMIA: onboard -> convite/join -> com-imc -> pre-avaliacao -> vo2max -> historico",
                    "201/200/200/200/len>=2",
                    f"onb={r_onb.status_code},join={r_join.status_code},imc={r_cimc.status_code},pre={r_pre.status_code},vo2={r_vo2.status_code},hist={len(hist_b) if isinstance(hist_b, list) else r_hist.status_code}",
                    ok_j1,
                    tier="T4",
                )

        # T4-J2: PERSONAL_AUTONOMO onboard -> purchase-plan personal_pro -> addMember 422 -> com-imc + imc
        if self._probe_wanted("T4-J2", area, "T4"):
            r_po, _ = register(c, kind="NONE")
            po_b = body_dict(r_po)
            po_tok, _ = tokens_of(po_b)
            po_uid = po_b.get("userId") or po_b.get("id")
            if not po_tok:
                self.record("T4-J2", area, "Jornada PERSONAL completa (precondicao registro)", "201", r_po.status_code, False, tier="T4")
            else:
                r_ponb = c.req("POST", "/onboarding/personal", token=po_tok, json_body={"name": f"Personal J2 {rnd()}"})
                ponb_b = body_dict(r_ponb)
                p_id = nested_dict(ponb_b, "tenant").get("id")
                p_tok = tokens_of(nested_dict(ponb_b, "auth"))[0] or po_tok
                r_buy = c.req(
                    "POST",
                    f"/tenants/{p_id}/purchase-plan",
                    token=p_tok,
                    tenant=p_id,
                    json_body={"planKey": "personal_pro", "priceId": "price_personal_pro_mensal"},
                ) if p_id else _Resp(-1, "", {})
                r_addm = c.req("POST", f"/tenants/{p_id}/members/{po_uid or 'u2'}", token=p_tok, tenant=p_id) if p_id else _Resp(-1, "", {})
                r_pcimc = c.req(
                    "POST",
                    "/clientes/com-imc",
                    token=p_tok,
                    tenant=p_id,
                    json_body={
                        "fullName": "Aluno Personal",
                        "email": f"j2_{rnd()}@probe.test",
                        "phone": "11977776666",
                        "cpf": fmt_cpf(cpf_valid()),
                        "dataNascimento": "1994-07-20",
                        "sexo": "FEMININO",
                        "academiaId": p_id,
                        "avaliadorId": po_uid,
                        "pesoGramas": 60000,
                        "alturaCm": 165,
                    },
                ) if p_id else _Resp(-1, "", {})
                cid_j2 = nested_dict(body_dict(r_pcimc), "cliente").get("id")
                r_pimc = c.req(
                    "POST",
                    "/avaliacoes/imc",
                    token=p_tok,
                    tenant=p_id,
                    json_body={
                        "cliente_id": cid_j2,
                        "protocolo_id": "protocolo_imc_oms",
                        "avaliador_id": po_uid,
                        "peso_gramas": 61000,
                        "altura_cm": 165,
                    },
                ) if cid_j2 else _Resp(-1, "", {})
                ok_j2 = (
                    r_ponb.status_code in (200, 201)
                    and r_buy.status_code == 200
                    and r_addm.status_code in (403, 422)
                    and r_pcimc.status_code in (200, 201)
                    and r_pimc.status_code == 200
                )
                self.record(
                    "T4-J2",
                    area,
                    "Jornada PERSONAL: onboard -> purchase personal_pro -> addMember 422 -> com-imc + imc",
                    "201/200/422/201/200",
                    f"onb={r_ponb.status_code},buy={r_buy.status_code},add={r_addm.status_code},cimc={r_pcimc.status_code},imc={r_pimc.status_code}",
                    ok_j2,
                    tier="T4",
                )

    # ------------------------------------------------------------------ Rate-limiter isolation (opt-in, LAST)
    def probes_rate_limit(self) -> None:
        area = "RATE-LIMIT"
        if not self.test_rate_limit or not self._probe_wanted("C12", area, "T2"):
            return
        c = self.c

        if not self.no_rate_limit_wait and c.refresh_fail_count >= 4 and c.refresh_window_start is not None:
            elapsed = time.time() - c.refresh_window_start
            remaining = max(0.0, 61.0 - elapsed)
            if remaining > 0:
                if not self.quiet:
                    print(f"       .. aguardando janela /auth/refresh ({remaining:.1f}s) antes de C12")
                time.sleep(remaining)
            c.refresh_window_start = None
            c.refresh_fail_count = 0

        u = Actor(c, "PERSONAL", retry_on_429=False)
        if not (u.access and u.refresh):
            self.record(
                "C12",
                area,
                "5x /register 400 nao bloqueiam /login ou /refresh; 429 retorna application/problem+json",
                "200/200/429+problem",
                f"actor_reg={u.reg_status}",
                False,
                note=f"Actor C12 falhou sem retry_on_429 (status={u.reg_status})",
                tier="T2",
            )
            return

        # 5 bad /auth/register (400) must NOT starve /auth/login or /auth/refresh
        reg_statuses = [
            register(c, "PERSONAL", omit_cpf=True, retry_on_429=False)[0].status_code
            for _ in range(5)
        ]

        r_login_ok, _ = login(c, u.payload["email"], u.payload["password"], retry_on_429=False)
        r_refresh_ok = c.req("POST", "/auth/refresh", json_body={"refreshToken": u.refresh}, retry_on_429=False)

        # Trigger captcha requirement (428) on /auth/login without solving it
        r_428 = _Resp(-1, "", {})
        for i in range(12):
            r_428 = c.req(
                "POST",
                "/auth/login",
                json_body={"login": f"rl_{rnd()}@probe.test", "password": f"Wrong!{i}"},
                retry_on_429=False,
                retry_on_428=False,
            )
            if r_428.status_code == 428:
                break

        reasons: list[str] = []
        if not all(s == 400 for s in reg_statuses):
            reasons.append(f"reg_statuses={reg_statuses} (esperado 5x 400)")
        if r_login_ok.status_code != 200:
            reasons.append(f"login={r_login_ok.status_code}")
        if r_refresh_ok.status_code != 200:
            reasons.append(f"refresh={r_refresh_ok.status_code}")
        reasons.extend(self._check_problem(r_428, 428))
        if r_428.header("X-Captcha-Required") != "true":
            reasons.append(f"X-Captcha-Required={r_428.header('X-Captcha-Required')}")
        if r_428.header("Retry-After"):
            reasons.append(f"Retry-After inesperado={r_428.header('Retry-After')}")

        ok_rl = len(reasons) == 0
        self.record(
            "C12",
            area,
            "5x /register 400 nao bloqueiam /login ou /refresh; 428 exige captcha (problem+json)",
            "200/200/428+problem",
            f"reg={reg_statuses},login={r_login_ok.status_code},ref={r_refresh_ok.status_code},rl={r_428.status_code}",
            ok_rl,
            note="; ".join(reasons),
            tier="T2",
        )

    # ------------------------------------------------------------------ Orchestrator
    def run(self) -> list[dict[str, Any]]:
        if not self.quiet:
            print("=" * 110)
            print(f"ProInsight black-box security probe  ->  {self.base}  (actuator: {self.actuator_base})")
            print("=" * 110)

        authn_specs = (
            [(f"A{i}", "AUTHN-401", "T1") for i in range(1, 10)]
            + [(f"A{i}", "AUTHN-401", "T2") for i in range(10, 16)]
            + [("A16", "ACTUATOR", "T2"), ("A17", "API-KEY", "T2"), ("A18", "TENANT-HDR", "T2")]
        )
        cpf_specs = (
            [(f"B{i}", "CPF/MODELO", "T1") for i in range(1, 10)]
            + [("B10", "ENUM-A1", "T2")]
            + [(f"B{i}", "CPF/MODELO", "T2") for i in range(11, 16)]
        )
        refresh_specs = (
            [(f"C{i}", "REFRESH", "T1") for i in range(1, 10)]
            + [("C10", "REFRESH", "T2"), ("C11", "REFRESH", "T2")]
        )
        deactivate_specs = (
            [(f"D{i}", "DEACTIVATE", "T1") for i in range(2, 6)]
            + [("D6", "DEACTIVATE", "T2")]
        )
        tenant_deact_specs = [(f"G{i}", "TENANT-DEACT", "T1") for i in range(1, 4)]
        self_update_specs = [("H1", "SELF-UPDATE", "T2"), ("H2", "SELF-UPDATE", "T2")]
        forgot_rl_specs = [("I1", "FORGOT-RL", "T2")]
        isolation_specs = (
            [("E1", "ISOLAMENTO", "T1"), ("E2", "CPF/MODELO", "T1")]
            + [(f"E{i}", "ISOLAMENTO", "T1") for i in range(3, 18)]
            + [(f"E{i}", "RBAC", "T1") for i in range(18, 21)]
            + [("E21", "RBAC", "T2"), ("E22", "ORACULO", "T2"), ("E23", "MODELO", "T2"), ("E24", "ISOLAMENTO", "T2"), ("E25", "IDOR", "T2"), ("E26", "ERROR-400", "T2"), ("E27", "IDOR", "T2")]
        )
        personal_specs = (
            [(f"F{i}", "PERSONAL/ACAD", "T1") for i in range(1, 4)]
            + [(f"F{i}", "PERSONAL/ACAD", "T2") for i in range(4, 8)]
        )
        t3_specs = [(f"T3-0{i}", "PAIRWISE", "T3") for i in range(1, 6)]
        t4_specs = [("T4-J1", "WORKFLOW", "T4"), ("T4-J2", "WORKFLOW", "T4")]
        rl_specs = [("C12", "RATE-LIMIT", "T2")]

        run_authn = self._group_enabled(authn_specs)
        run_cpf = self._group_enabled(cpf_specs)
        run_refresh = self._group_enabled(refresh_specs)
        run_deactivate = self._group_enabled(deactivate_specs)
        run_tenant_deact = self._group_enabled(tenant_deact_specs)
        run_self_update = self._group_enabled(self_update_specs)
        run_forgot_rl = self._group_enabled(forgot_rl_specs)
        run_isolation = self._group_enabled(isolation_specs)
        run_personal = self._group_enabled(personal_specs)
        run_t3 = self._group_enabled(t3_specs)
        run_t4 = self._group_enabled(t4_specs)
        run_rl = self.test_rate_limit and self._group_enabled(rl_specs)

        need_actors = any([
            self._probe_wanted("A12", "AUTHN-401", "T2"),
            self._probe_wanted("A13", "AUTHN-401", "T2"),
            self._probe_wanted("A16", "ACTUATOR", "T2"),
            self._probe_wanted("A17", "API-KEY", "T2"),
            self._probe_wanted("A18", "TENANT-HDR", "T2"),
            any(self._probe_wanted(f"B{i}", "CPF/MODELO", "T2") for i in range(11, 15)),
            run_isolation,
            self._probe_wanted("T3-01", "PAIRWISE", "T3"),
            self._probe_wanted("T3-03", "PAIRWISE", "T3"),
            self._probe_wanted("T3-05", "PAIRWISE", "T3"),
        ])
        need_admin = any([
            self._probe_wanted("A16", "ACTUATOR", "T2"),
            run_deactivate,
            run_tenant_deact,
            self._probe_wanted("T3-03", "PAIRWISE", "T3"),
        ])

        acad_a: Actor | None = None
        acad_b: Actor | None = None
        admin_tok: str | None = None
        admin_status: int = 0

        if need_actors:
            acad_a = Actor(self.c, "ACADEMIA")
            acad_b = Actor(self.c, "ACADEMIA")
        if need_admin:
            admin_tok, admin_status = self._login_admin()

        if run_authn:
            self.probes_authn(acad_a, admin_tok)
        if run_cpf:
            self.probes_cpf(acad_a, acad_b)
        if run_refresh:
            self.probes_refresh()
        if run_deactivate:
            self.probes_admin_deactivate(admin_tok, admin_status)
        if run_tenant_deact:
            self.probes_tenant_deactivate(admin_tok, admin_status)
        if run_self_update:
            self.probes_self_update()
        if run_forgot_rl:
            self.probes_forgot_rate_limit()
        if run_isolation:
            self.probes_isolation(acad_a, acad_b)
        if run_personal:
            self.probes_personal_vs_academia()
        if run_t3:
            self.probes_tier3(acad_a, acad_b, admin_tok)
        if run_t4:
            self.probes_tier4()
        if run_rl:
            self.probes_rate_limit()

        return self.results


# --------------------------------------------------------------------------- CLI

def build_arg_parser() -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(
        description="ProInsight black-box / opaque-box HTTP security probe suite."
    )
    ap.add_argument("--base", default="http://localhost:8080", help="API base URL (default: http://localhost:8080)")
    ap.add_argument(
        "--actuator-base",
        default=None,
        help="Actuator base URL (defaults to --base; use http://localhost:8081 under Spring 'local' profile)",
    )
    ap.add_argument("--json", default=None, help="Path to write JSON probe results array")
    ap.add_argument("--tier", action="append", default=None, help="Filter tiers: T1, T2, T3, T4, or all (repeatable/comma-separated)")
    ap.add_argument("--area", action="append", default=None, help="Filter areas (repeatable/comma-separated substring match)")
    ap.add_argument("--id", action="append", default=None, help="Filter probe IDs (repeatable/comma-separated exact match)")
    ap.add_argument("--timeout", type=float, default=15.0, help="HTTP request timeout in seconds (default: 15.0)")
    ap.add_argument("--jwt-secret", default=os.environ.get("JWT_SECRET"), help="Base64/raw JWT secret for A12-A14/T3-01 (env: JWT_SECRET)")
    ap.add_argument("--api-key", default=os.environ.get("PROINSIGHT_API_KEY"), help="Valid pk_* API key for A17 (env: PROINSIGHT_API_KEY)")
    ap.add_argument("--api-key-tenant", default=os.environ.get("PROINSIGHT_API_KEY_TENANT"), help="Tenant ID owning --api-key (env: PROINSIGHT_API_KEY_TENANT)")
    ap.add_argument("--admin-email", default=os.environ.get("PROINSIGHT_ADMIN_EMAIL", "admin@proinsight.com"), help="SuperAdmin login (env: PROINSIGHT_ADMIN_EMAIL)")
    ap.add_argument("--admin-password", default=os.environ.get("PROINSIGHT_ADMIN_PASSWORD", "Admin@123"), help="SuperAdmin password (env: PROINSIGHT_ADMIN_PASSWORD)")
    ap.add_argument("--log-file", default=os.environ.get("PROINSIGHT_LOG_FILE"), help="Path to application log file for C11 reset token extraction")
    ap.add_argument("--test-rate-limit", action="store_true", help="Run opt-in C12 rate-limiter isolation probe at the end")
    ap.add_argument(
        "--captcha-token",
        default=os.environ.get("PROINSIGHT_CAPTCHA_TOKEN", "dev-captcha-ok"),
        help="Token de captcha para retry automatico em 428 (env: PROINSIGHT_CAPTCHA_TOKEN, default: dev-captcha-ok)",
    )
    ap.add_argument(
        "--no-rate-limit-wait",
        action="store_true",
        help="Do not sleep on 429 rate-limit retries (T3-04 iat sleep still runs; full runs may require waiting on /auth/refresh 10/min bucket)",
    )
    return ap


def main(argv: list[str] | None = None) -> int:
    ap = build_arg_parser()
    args = ap.parse_args(argv)
    random.seed()

    runner = ProbeRunner(
        base=args.base,
        actuator_base=args.actuator_base,
        timeout=args.timeout,
        jwt_secret=args.jwt_secret,
        api_key=args.api_key,
        api_key_tenant=args.api_key_tenant,
        admin_email=args.admin_email,
        admin_password=args.admin_password,
        log_file=args.log_file,
        tiers=args.tier,
        areas=args.area,
        ids=args.id,
        test_rate_limit=args.test_rate_limit,
        no_rate_limit_wait=args.no_rate_limit_wait,
        captcha_token=args.captcha_token,
    )
    results = runner.run()

    fails = [r for r in results if r["status"] == "FAIL"]
    skips = [r for r in results if r["status"] == "SKIP"]
    passes = [r for r in results if r["status"] == "PASS"]

    print("=" * 110)
    print(f"TOTAL={len(results)}  PASS={len(passes)}  FAIL={len(fails)}  SKIP={len(skips)}")
    if runner.c.slow:
        print(f"\nRequisicoes lentas (>5s): {len(runner.c.slow)}")
        for s in runner.c.slow:
            print("   ", s)
    if runner.c.rate_limited:
        print(
            f"\nRate limiter acionado {len(runner.c.rate_limited)}x em: "
            f"{sorted(set(p for _, p in runner.c.rate_limited))}"
        )
    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(results, f, ensure_ascii=False, indent=2)

    return 0 if not fails else min(len(fails), 255)


if __name__ == "__main__":
    sys.exit(main())
