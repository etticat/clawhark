#!/usr/bin/env python3
"""Provision a ClawHark watch with a local Drive OAuth refresh token.

The app owns the secure storage. This helper only writes the legacy plaintext
preference file that AuthManager already migrates into EncryptedSharedPreferences
on the next app start. It never prints token values and only touches the ADB
serial passed on the command line.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.sax.saxutils
from pathlib import Path
from typing import Any


PACKAGE = "ai.etti.clawhark"
DEFAULT_CREDENTIALS = "~/.clawhark/credentials.json"
TOKEN_URL = "https://oauth2.googleapis.com/token"
DRIVE_ABOUT_URL = (
    "https://www.googleapis.com/drive/v3/about"
    "?fields=user(emailAddress,displayName,permissionId)"
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB serial/IP:port for the target watch")
    parser.add_argument(
        "--credentials",
        default=os.environ.get("CLAWHARK_CREDENTIALS", DEFAULT_CREDENTIALS),
        help="JSON with client_id, optional client_secret, and refresh_token",
    )
    parser.add_argument("--client-id", default=os.environ.get("CLAW_HARK_DRIVE_CLIENT_ID", ""))
    parser.add_argument("--client-secret", default=os.environ.get("CLAW_HARK_DRIVE_CLIENT_SECRET", ""))
    parser.add_argument("--refresh-token", default=os.environ.get("CLAW_HARK_DRIVE_REFRESH_TOKEN", ""))
    parser.add_argument("--require-email", default="", help="Abort unless Drive identity matches")
    parser.add_argument("--package", default=PACKAGE)
    parser.add_argument("--require-model-contains", default="")
    parser.add_argument("--skip-drive-validation", action="store_true")
    parser.add_argument("--no-restart", action="store_true")
    args = parser.parse_args(argv)

    credentials = load_credentials(args)
    missing = [key for key in ("client_id", "refresh_token") if not credentials.get(key)]
    if missing:
        print(
            "missing required credential fields: " + ", ".join(missing),
            file=sys.stderr,
        )
        return 2

    if run_adb(args.serial, "get-state").stdout.strip() != "device":
        print(f"ADB target is not online: {args.serial}", file=sys.stderr)
        return 2

    model = run_adb(args.serial, "shell", "getprop", "ro.product.model").stdout.strip()
    if args.require_model_contains and args.require_model_contains.lower() not in model.lower():
        print(
            f"ADB target model mismatch: {model!r} does not contain "
            f"{args.require_model_contains!r}",
            file=sys.stderr,
        )
        return 2

    package_check = run_adb(
        args.serial,
        "shell",
        "dumpsys",
        "package",
        args.package,
        check=False,
    ).stdout
    if f"Package [{args.package}]" not in package_check:
        print(f"{args.package} is not installed on {args.serial}", file=sys.stderr)
        return 2

    account_email = ""
    if not args.skip_drive_validation:
        access_token = refresh_access_token(credentials)
        account_email = drive_account_email(access_token)
        if args.require_email and account_email.lower() != args.require_email.lower():
            print(
                f"Drive account mismatch: got {account_email}, expected {args.require_email}",
                file=sys.stderr,
            )
            return 2

    push_legacy_auth_prefs(
        serial=args.serial,
        package=args.package,
        refresh_token=credentials["refresh_token"],
    )

    if not args.no_restart:
        run_adb(args.serial, "shell", "am", "force-stop", args.package, check=False)
        run_adb(
            args.serial,
            "shell",
            "am",
            "start",
            "-n",
            f"{args.package}/.MainActivity",
            check=False,
        )
        time.sleep(2)

    print(f"provisioned {args.package} on {args.serial}")
    print(f"model: {model}")
    if account_email:
        print(f"validated_drive_account: {account_email}")
    print("token_values_printed: no")
    print("note: app migrates the legacy preference into encrypted storage on startup")
    return 0


def load_credentials(args: argparse.Namespace) -> dict[str, str]:
    result = {
        "client_id": args.client_id,
        "client_secret": args.client_secret,
        "refresh_token": args.refresh_token,
    }
    path = Path(os.path.expanduser(args.credentials))
    if path.is_file():
        data = json.loads(path.read_text())
        for key in result:
            if not result[key] and data.get(key):
                result[key] = str(data[key])
    return result


def refresh_access_token(credentials: dict[str, str]) -> str:
    fields = {
        "client_id": credentials["client_id"],
        "refresh_token": credentials["refresh_token"],
        "grant_type": "refresh_token",
    }
    if credentials.get("client_secret"):
        fields["client_secret"] = credentials["client_secret"]
    data = post_form(TOKEN_URL, fields)
    token = data.get("access_token")
    if not token:
        raise SystemExit("token refresh succeeded without access_token")
    return str(token)


def drive_account_email(access_token: str) -> str:
    request = urllib.request.Request(
        DRIVE_ABOUT_URL,
        headers={"Authorization": f"Bearer {access_token}"},
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        data = json.load(response)
    email = (data.get("user") or {}).get("emailAddress")
    if not email:
        raise SystemExit("Drive account identity lookup returned no email")
    return str(email)


def post_form(url: str, fields: dict[str, str]) -> dict[str, Any]:
    body = urllib.parse.urlencode(fields).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.load(response)
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", "replace")
        try:
            error = json.loads(raw)
            message = error.get("error_description") or error.get("error") or f"HTTP {exc.code}"
        except json.JSONDecodeError:
            message = f"HTTP {exc.code}"
        raise SystemExit(f"Drive token validation failed: {message}") from exc


def push_legacy_auth_prefs(*, serial: str, package: str, refresh_token: str) -> None:
    escaped = xml.sax.saxutils.escape(refresh_token)
    xml = (
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
        "<map>\n"
        f"    <string name=\"refresh_token\">{escaped}</string>\n"
        "    <long name=\"token_expiry\" value=\"0\" />\n"
        "</map>\n"
    )
    with tempfile.NamedTemporaryFile("w", delete=False) as tmp:
        tmp.write(xml)
        tmp_path = tmp.name
    remote_tmp = "/data/local/tmp/clawhark_auth.xml"
    try:
        run_adb(serial, "push", tmp_path, remote_tmp)
        run_adb(
            serial,
            "shell",
            "run-as",
            package,
            "sh",
            "-c",
            (
                "mkdir -p shared_prefs && "
                f"cp {remote_tmp} shared_prefs/clawhark_auth.xml && "
                "chmod 660 shared_prefs/clawhark_auth.xml"
            ),
        )
    finally:
        try:
            os.unlink(tmp_path)
        except OSError:
            pass
        run_adb(serial, "shell", "rm", "-f", remote_tmp, check=False)


def run_adb(serial: str, *args: str, check: bool = True) -> subprocess.CompletedProcess[str]:
    command = ["adb", "-s", serial, *args]
    result = subprocess.run(
        command,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if check and result.returncode != 0:
        stderr = result.stderr.strip() or result.stdout.strip()
        raise SystemExit(f"adb command failed: {' '.join(command[:4])} ... {stderr}")
    return result


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
