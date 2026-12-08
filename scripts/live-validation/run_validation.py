"""CLI for the reusable live validation harness.

Examples:
    python scripts/live-validation/run_validation.py --list
    python scripts/live-validation/run_validation.py --scenario m01 \
        --base http://localhost:8080 \
        --report target/validation/M01/live.json

The report never includes passwords or tokens.
"""
from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
PROJECT_ROOT = SCRIPT_DIR.parents[1]
sys.path.insert(0, str(SCRIPT_DIR))

from lv_harness import LiveApi, ValidationContext, ValidationTransportError  # noqa: E402
from scenarios import m01_foundation  # noqa: E402


SCENARIOS = {
    "m01": m01_foundation.run,
}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Validacao black-box reutilizavel do ProInsight",
    )
    parser.add_argument("--scenario", default="m01",
                        help="Cenario a executar (use --list para ver todos)")
    parser.add_argument("--base", default="http://localhost:8080",
                        help="URL da API")
    parser.add_argument("--report", default=None,
                        help="Caminho do relatorio JSON")
    parser.add_argument("--timeout", type=float, default=20.0,
                        help="Timeout HTTP em segundos")
    parser.add_argument("--captcha-token", default=os.getenv("PROINSIGHT_CAPTCHA_TOKEN", ""),
                        help="Token de captcha de desenvolvimento")
    parser.add_argument("--admin-email", default=os.getenv("PROINSIGHT_ADMIN_EMAIL", ""),
                        help="Login do SUPER_ADMIN para cenarios administrativos")
    parser.add_argument("--admin-password", default=os.getenv("PROINSIGHT_ADMIN_PASSWORD", ""),
                        help="Senha do SUPER_ADMIN")
    parser.add_argument("--list", action="store_true",
                        help="Lista cenarios disponiveis e encerra")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if args.list:
        for name, runner in SCENARIOS.items():
            print(f"{name}: {runner.__module__}")
        return 0

    if args.scenario not in SCENARIOS:
        print(f"Cenario desconhecido: {args.scenario}", file=sys.stderr)
        print(f"Disponiveis: {', '.join(SCENARIOS)}", file=sys.stderr)
        return 2

    report_path = args.report
    if not report_path:
        report_path = PROJECT_ROOT / "target" / "validation" / args.scenario / "live.json"

    api = LiveApi(
        args.base,
        captcha_token=args.captcha_token or None,
        timeout=args.timeout,
    )
    ctx = ValidationContext(api, args.scenario)

    try:
        SCENARIOS[args.scenario](
            ctx,
            admin_identity=args.admin_email or None,
            admin_password=args.admin_password or None,
        )
    except ValidationTransportError as exc:
        print(f"Falha de transporte: {exc}", file=sys.stderr)
        ctx.fail("TRANSPORT", "harness", "Aplicacao acessivel por HTTP", str(exc))
    finally:
        ctx.write_report(report_path, args.base)

    counts = ctx.summary()
    print(
        f"\nResumo: PASS={counts['PASS']} FAIL={counts['FAIL']} "
        f"SKIP={counts['SKIP']} WARN={counts['WARN']}"
    )
    return 1 if counts["FAIL"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
