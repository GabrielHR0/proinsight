"""
Reusable black-box validation harness for ProInsight.

The harness is intentionally dependency-free (Python standard library only) and
talks to the running application exclusively through HTTP. Scenarios create
real users, organizations and sessions; no Spring context, mocks or direct
database access are used.

Usage:
    python scripts/live-validation/run_validation.py --scenario m01 \
        --base http://localhost:8080 \
        --report target/validation/M01/live.json
"""
from __future__ import annotations

import base64
import json
import random
import string
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable


class ValidationTransportError(RuntimeError):
    """The application could not be reached or returned a non-HTTP failure."""


@dataclass
class Response:
    status: int
    path: str
    text: str
    headers: dict[str, str]
    elapsed: float

    def json(self) -> Any:
        if not self.text:
            return {}
        try:
            return json.loads(self.text)
        except json.JSONDecodeError:
            return {}

    def header(self, name: str, default: str = "") -> str:
        target = name.lower()
        for key, value in self.headers.items():
            if key.lower() == target:
                return value
        return default

    def problem_title(self) -> str:
        body = self.json()
        if isinstance(body, dict):
            return str(body.get("title") or body.get("detail") or "")
        return ""

    def summary(self, limit: int = 700) -> str:
        body = redact(self.text)[:limit]
        return f"status={self.status} path={self.path} body={body}"


class HttpClient:
    def __init__(self, base_url: str, *, timeout: float = 20.0,
                 captcha_token: str | None = None):
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        self.captcha_token = captcha_token

    def request(
        self,
        method: str,
        path: str,
        *,
        json_body: Any | None = None,
        token: str | None = None,
        tenant: str | None = None,
        headers: dict[str, str] | None = None,
        retry_captcha: bool = True,
    ) -> Response:
        url = self.base_url + (path if path.startswith("/") else "/" + path)
        request_headers = {
            "Accept": "application/json, application/problem+json",
            "User-Agent": "proinsight-live-validation/1.0",
        }
        if token:
            request_headers["Authorization"] = f"Bearer {token}"
        if tenant:
            request_headers["X-Academia-Id"] = tenant
        if headers:
            request_headers.update(headers)
        if self.captcha_token and path.startswith("/api/v1/auth/"):
            request_headers["X-Captcha-Token"] = self.captcha_token

        data = None
        if json_body is not None:
            data = json.dumps(json_body, ensure_ascii=False).encode("utf-8")
            request_headers["Content-Type"] = "application/json; charset=utf-8"

        req = urllib.request.Request(url, data=data, headers=request_headers,
                                     method=method.upper())
        started = time.perf_counter()
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as response:
                status = response.status
                raw = response.read().decode("utf-8", errors="replace")
                response_headers = dict(response.headers.items())
        except urllib.error.HTTPError as exc:
            status = exc.code
            raw = exc.read().decode("utf-8", errors="replace")
            response_headers = dict(exc.headers.items()) if exc.headers else {}
        except urllib.error.URLError as exc:
            raise ValidationTransportError(
                f"Falha de transporte em {method.upper()} {url}: {exc.reason}"
            ) from exc

        elapsed = time.perf_counter() - started
        result = Response(status, path, raw, response_headers, elapsed)

        # Authentication endpoints may answer 428 when the captcha is required.
        # In local/test the dev token satisfies it; retry once with the header.
        if (status == 428 and retry_captcha and self.captcha_token
                and path.startswith("/api/v1/auth/")):
            retry_headers = dict(headers or {})
            retry_headers["X-Captcha-Token"] = self.captcha_token
            return self.request(
                method, path, json_body=json_body, token=token, tenant=tenant,
                headers=retry_headers, retry_captcha=False,
            )
        return result


def redact(value: Any) -> str:
    """Serialize a value with credentials removed before putting it in a report."""
    secret_keys = {
        "password", "currentPassword", "newPassword", "token", "refreshToken",
        "accessToken", "authorization", "jwt", "secret", "captchaToken",
    }

    def scrub(item: Any) -> Any:
        if isinstance(item, dict):
            return {
                key: ("<redacted>" if key in secret_keys else scrub(val))
                for key, val in item.items()
            }
        if isinstance(item, list):
            return [scrub(entry) for entry in item]
        return item

    try:
        parsed = json.loads(value) if isinstance(value, str) else value
        return json.dumps(scrub(parsed), ensure_ascii=False)
    except (TypeError, json.JSONDecodeError):
        return str(value)


def random_suffix(length: int = 10) -> str:
    alphabet = string.ascii_lowercase + string.digits
    return "".join(random.choices(alphabet, k=length))


def generate_cpf() -> str:
    while True:
        base = [random.randint(0, 9) for _ in range(9)]
        if len(set(base)) > 1:
            break
    for _ in range(2):
        total = sum(digit * weight for digit, weight in zip(base, range(len(base) + 1, 1, -1)))
        remainder = (total * 10) % 11
        base.append(0 if remainder == 10 else remainder)
    return "".join(map(str, base))


def format_cpf(cpf: str) -> str:
    return f"{cpf[:3]}.{cpf[3:6]}.{cpf[6:9]}-{cpf[9:]}"


def generate_cnpj() -> str:
    while True:
        base = [random.randint(0, 9) for _ in range(8)] + [0, 0, 0, 1]
        if len(set(base[:8])) > 1:
            break
    for weights in (
        [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2],
        [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2],
    ):
        total = sum(digit * weight for digit, weight in zip(base, weights))
        remainder = total % 11
        base.append(0 if remainder < 2 else 11 - remainder)
    return "".join(map(str, base))


def format_cnpj(cnpj: str) -> str:
    return f"{cnpj[:2]}.{cnpj[2:5]}.{cnpj[5:8]}/{cnpj[8:12]}-{cnpj[12:]}"


@dataclass
class Actor:
    email: str
    username: str
    password: str
    cpf: str
    access: str = ""
    refresh: str = ""
    user_id: str = ""
    tenant_ids: list[str] = field(default_factory=list)

    @property
    def tenant_id(self) -> str:
        return self.tenant_ids[0] if self.tenant_ids else ""

    @classmethod
    def from_login(cls, body: dict[str, Any], *, email: str, username: str,
                   password: str, cpf: str) -> "Actor":
        permissions = body.get("academiaPermissoes") or {}
        return cls(
            email=email,
            username=username,
            password=password,
            cpf=cpf,
            access=str(body.get("token") or ""),
            refresh=str(body.get("refreshToken") or ""),
            user_id=str(body.get("userId") or ""),
            tenant_ids=list(permissions.keys()),
        )

    def rotated(self, body: dict[str, Any]) -> "Actor":
        permissions = body.get("academiaPermissoes") or {}
        return Actor(
            email=self.email,
            username=self.username,
            password=self.password,
            cpf=self.cpf,
            access=str(body.get("token") or ""),
            refresh=str(body.get("refreshToken") or ""),
            user_id=str(body.get("userId") or self.user_id),
            tenant_ids=list(permissions.keys()) or list(self.tenant_ids),
        )


class LiveApi:
    def __init__(self, base_url: str, *, captcha_token: str | None = None,
                 timeout: float = 20.0):
        self.http = HttpClient(base_url, captcha_token=captcha_token, timeout=timeout)

    def register_academy(self, prefix: str = "m01-academia") -> tuple[Response, Actor]:
        suffix = random_suffix()
        cpf = generate_cpf()
        cnpj = generate_cnpj()
        email = f"{prefix}.{suffix}@validation.local"
        username = f"{prefix}.{suffix}"
        password = "Valid@12345"
        payload = {
            "email": email,
            "password": password,
            "userName": username,
            "cref": f"CREF-{suffix[:6]}",
            "cpf": format_cpf(cpf),
            "tenantType": "ACADEMIA",
            "tenantName": f"Academia Validacao {suffix}",
            "documentNumber": format_cnpj(cnpj),
            "razaoSocial": f"Academia Validacao {suffix} LTDA",
            "tenantEmail": email,
            "telefone": "11999998888",
            "endereco": {
                "rua": "Rua da Validacao",
                "numero": "100",
                "cidade": "Sao Paulo",
                "estado": "SP",
                "cep": "01000-000",
            },
        }
        response = self.http.request("POST", "/api/v1/auth/register", json_body=payload)
        body = response.json() if response.status < 300 else {}
        actor = Actor.from_login(
            body, email=email, username=username, password=password,
            cpf=cpf,
        ) if body else Actor(email, username, password, cpf)
        return response, actor

    def register_personal(self, prefix: str = "m01-personal") -> tuple[Response, Actor]:
        suffix = random_suffix()
        cpf = generate_cpf()
        email = f"{prefix}.{suffix}@validation.local"
        username = f"{prefix}.{suffix}"
        password = "Valid@12345"
        payload = {
            "email": email,
            "password": password,
            "userName": username,
            "cref": f"CREF-{suffix[:6]}",
            "cpf": format_cpf(cpf),
            "tenantType": "PERSONAL_AUTONOMO",
            "tenantName": f"Personal Validacao {suffix}",
        }
        response = self.http.request("POST", "/api/v1/auth/register", json_body=payload)
        body = response.json() if response.status < 300 else {}
        actor = Actor.from_login(
            body, email=email, username=username, password=password,
            cpf=cpf,
        ) if body else Actor(email, username, password, cpf)
        return response, actor

    def login(self, identity: str, password: str) -> Response:
        return self.http.request(
            "POST", "/api/v1/auth/login",
            json_body={"login": identity, "password": password},
        )

    def refresh(self, actor: Actor) -> Response:
        return self.http.request(
            "POST", "/api/v1/auth/refresh",
            json_body={"refreshToken": actor.refresh},
        )

    def logout(self, actor: Actor) -> Response:
        return self.http.request(
            "POST", "/api/v1/auth/logout", token=actor.access,
            tenant=actor.tenant_id or None,
        )

    def me(self, actor: Actor, tenant: str | None = None) -> Response:
        return self.http.request(
            "GET", "/api/v1/auth/me", token=actor.access,
            tenant=tenant if tenant is not None else (actor.tenant_id or None),
        )

    def me_tenant(self, actor: Actor, tenant: str | None = None) -> Response:
        return self.http.request(
            "GET", "/api/v1/auth/me/tenant", token=actor.access,
            tenant=tenant if tenant is not None else (actor.tenant_id or None),
        )

    def update_my_tenant(self, actor: Actor, payload: dict[str, Any],
                         tenant: str | None = None) -> Response:
        return self.http.request(
            "PUT", "/api/v1/auth/me/tenant", token=actor.access,
            tenant=tenant if tenant is not None else (actor.tenant_id or None),
            json_body=payload,
        )

    def my_tenants(self, actor: Actor) -> Response:
        return self.http.request(
            "GET", "/api/v1/tenants/my?size=20", token=actor.access,
        )

    def get_tenant(self, actor: Actor, tenant_id: str, header: str | None = None) -> Response:
        return self.http.request(
            "GET", f"/api/v1/tenants/{tenant_id}", token=actor.access,
            tenant=header,
        )

    def update_tenant(self, actor: Actor, tenant_id: str, payload: dict[str, Any],
                      header: str | None = None) -> Response:
        return self.http.request(
            "PUT", f"/api/v1/tenants/{tenant_id}", token=actor.access,
            tenant=header,
            json_body=payload,
        )

    def purchase_plan(self, actor: Actor, tenant_id: str, plan_key: str,
                      price_id: str | None = None, coupon: str | None = None) -> Response:
        return self.http.request(
            "POST", f"/api/v1/tenants/{tenant_id}/purchase-plan", token=actor.access,
            tenant=tenant_id,
            json_body={"planKey": plan_key, "priceId": price_id, "couponCode": coupon},
        )

    def plans(self) -> Response:
        return self.http.request("GET", "/api/v1/plans?size=50")

    def prices_for_plan(self, plan_key: str) -> Response:
        return self.http.request("GET", f"/api/v1/prices/plan/{plan_key}?size=50")

    def calculate_price(self, price_id: str, coupon: str | None = None) -> Response:
        suffix = f"?couponCode={urllib.parse.quote(coupon)}" if coupon else ""
        return self.http.request("POST", f"/api/v1/prices/{price_id}/calculate{suffix}")

    def change_password(self, actor: Actor, current_password: str,
                        new_password: str) -> Response:
        return self.http.request(
            "PUT", "/api/v1/auth/me/password", token=actor.access,
            tenant=actor.tenant_id or None,
            json_body={"currentPassword": current_password, "newPassword": new_password},
        )

    def admin_toggle_active(self, admin_access: str, user_id: str) -> Response:
        return self.http.request(
            "PATCH", f"/api/v1/admin/users/{user_id}/toggle-active",
            token=admin_access,
        )


class ValidationContext:
    def __init__(self, api: LiveApi, scenario: str):
        self.api = api
        self.scenario = scenario
        self.results: list[dict[str, Any]] = []
        self.actors: dict[str, Actor] = {}
        self.started_at = datetime.now(timezone.utc).isoformat()

    def manual_actor(self, name: str, actor: Actor) -> None:
        """Register an actor for the human validation checklist.

        The object is serialized only when the report is written, so password
        changes performed later in the scenario are reflected in the artifact.
        Credentials never enter the main JSON report.
        """
        self.actors[name] = actor

    def record(self, check_id: str, area: str, description: str, status: str,
               evidence: str = "") -> None:
        self.results.append({
            "id": check_id,
            "area": area,
            "description": description,
            "status": status,
            "evidence": evidence,
        })
        print(f"[{status}] {check_id} {area} :: {description}"
              + (f" | {evidence}" if evidence else ""))

    def pass_(self, check_id: str, area: str, description: str, evidence: str = "") -> None:
        self.record(check_id, area, description, "PASS", evidence)

    def fail(self, check_id: str, area: str, description: str, evidence: str = "") -> None:
        self.record(check_id, area, description, "FAIL", evidence)

    def skip(self, check_id: str, area: str, description: str, reason: str) -> None:
        self.record(check_id, area, description, "SKIP", reason)

    def warn(self, check_id: str, area: str, description: str, evidence: str = "") -> None:
        self.record(check_id, area, description, "WARN", evidence)

    def check(self, check_id: str, area: str, description: str, condition: bool,
              evidence: str = "") -> bool:
        if condition:
            self.pass_(check_id, area, description, evidence)
        else:
            self.fail(check_id, area, description, evidence)
        return condition

    def expect_status(self, check_id: str, area: str, description: str,
                      response: Response, allowed: int | list[int],
                      *, note: str = "") -> bool:
        allowed_list = allowed if isinstance(allowed, list) else [allowed]
        evidence = f"status={response.status} expected={allowed_list}"
        if note:
            evidence += f" note={note}"
        if response.status not in allowed_list:
            evidence += f" title={response.problem_title()}"
            if response.status >= 500 or response.text:
                evidence += f" body={redact(response.text)[:500]}"
        return self.check(check_id, area, description, response.status in allowed_list, evidence)

    def expect_json(self, check_id: str, area: str, description: str,
                    response: Response, predicate: Callable[[dict[str, Any]], bool],
                    evidence: str = "") -> bool:
        body = response.json()
        condition = isinstance(body, dict) and predicate(body)
        if not condition:
            evidence = (evidence + " | " if evidence else "") + f"status={response.status} body={redact(response.text)[:500]}"
        return self.check(check_id, area, description, condition, evidence)

    def summary(self) -> dict[str, int]:
        counts = {"PASS": 0, "FAIL": 0, "SKIP": 0, "WARN": 0}
        for result in self.results:
            counts[result["status"]] = counts.get(result["status"], 0) + 1
        return counts

    def report(self, base_url: str) -> dict[str, Any]:
        return {
            "scenario": self.scenario,
            "startedAt": self.started_at,
            "finishedAt": datetime.now(timezone.utc).isoformat(),
            "baseUrl": base_url,
            "summary": self.summary(),
            "results": self.results,
        }

    def write_report(self, path: str | Path, base_url: str) -> None:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(
            json.dumps(self.report(base_url), ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        print(f"\nRelatorio: {target}")

        if self.actors:
            actors_path = target.with_name("actors.json")
            actors_payload = {
                name: {
                    "email": actor.email,
                    "username": actor.username,
                    "password": actor.password,
                    "cpf": actor.cpf,
                    "userId": actor.user_id,
                    "tenantIds": actor.tenant_ids,
                }
                for name, actor in self.actors.items()
            }
            actors_path.write_text(
                json.dumps(actors_payload, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
            print(f"Atores para validacao manual (nao versionar): {actors_path}")


def read_page_content(response: Response) -> list[dict[str, Any]]:
    body = response.json()
    if isinstance(body, dict) and isinstance(body.get("content"), list):
        return [item for item in body["content"] if isinstance(item, dict)]
    return []


def find_item(items: list[dict[str, Any]], key: str, value: Any) -> dict[str, Any] | None:
    for item in items:
        if item.get(key) == value:
            return item
    return None


def entitlement(tenant: dict[str, Any], feature_key: str) -> dict[str, Any] | None:
    entitlements = tenant.get("tenantEntitlements") or []
    if isinstance(entitlements, list):
        for item in entitlements:
            if isinstance(item, dict) and item.get("featureKey") == feature_key:
                return item
    return None


def basic_auth_header(identity: str, password: str) -> str:
    encoded = base64.b64encode(f"{identity}:{password}".encode("utf-8")).decode("ascii")
    return f"Basic {encoded}"
