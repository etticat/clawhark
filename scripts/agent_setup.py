#!/usr/bin/env python3
"""Give an agent its own access to the user's ClawHark Drive folder.

Run by the agent, approved by the human. Uses Google's device-code flow with the same
OAuth client as the ClawHark apps, because the `drive.file` scope is per client: only
this client can see the files the watch created. The ClawHark phone app prints the
exact command (with the client id) inside the prompt it gives the user.

    python3 scripts/agent_setup.py --client-id '<id>.apps.googleusercontent.com' [--client-secret '<secret>']

Writes ~/.clawhark/credentials.json (mode 600) and checks that ClawHark/ is visible.
Standard library only. Talks to Google and nothing else.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import clawhark_drive as drive  # noqa: E402

DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
SCOPE = "https://www.googleapis.com/auth/drive.file"
DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"


def say(message: str = "") -> None:
    print(message, flush=True)


def request_code(client_id: str) -> dict:
    status, body = drive.post_form(DEVICE_CODE_URL, {"client_id": client_id, "scope": SCOPE})
    if status != 200 or "device_code" not in body:
        detail = body.get("error_description") or body.get("error") or f"HTTP {status}"
        raise drive.DriveError(f"Google would not issue a code: {detail}")
    return body


def wait_for_approval(client_id: str, client_secret: str, code: dict) -> str:
    interval = max(int(code.get("interval", 5)), 5)
    deadline = time.monotonic() + int(code.get("expires_in", 1800))
    while time.monotonic() < deadline:
        time.sleep(interval)
        status, body = drive.post_form(
            drive.TOKEN_URL,
            {
                "client_id": client_id,
                "client_secret": client_secret,
                "device_code": code["device_code"],
                "grant_type": DEVICE_GRANT,
            },
        )
        if status == 200 and body.get("refresh_token"):
            return body["refresh_token"]
        error = body.get("error", "")
        if error == "authorization_pending":
            continue
        if error == "slow_down":
            interval += 5
            continue
        if error == "access_denied":
            raise drive.DriveError("Access was declined in Google.")
        if error == "expired_token":
            break
        raise drive.DriveError(f"Google returned: {body.get('error_description') or error or f'HTTP {status}'}")
    raise drive.DriveError("The code expired before it was approved. Run this again for a fresh code.")


def save_credentials(path: Path, client_id: str, client_secret: str, refresh_token: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    os.chmod(path.parent, 0o700)
    payload = json.dumps(
        {"client_id": client_id, "client_secret": client_secret, "refresh_token": refresh_token}, indent=2
    )
    # Create with 0600 from the start so the token is never briefly world-readable.
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        handle.write(payload + "\n")
    os.chmod(path, 0o600)


def verify(creds: dict) -> int:
    token = drive.access_token(creds)
    about = drive.api(token, "GET", f"{drive.DRIVE_API}/about?fields=user(emailAddress)")
    say(f"Connected as {about.get('user', {}).get('emailAddress', 'unknown account')}.")
    folder_id = drive.find_folder(token)
    if not folder_id:
        say(
            "No ClawHark folder is visible yet. Either the watch has not uploaded anything, or "
            "this is a different Google account from the one the watch uses."
        )
        return 2
    recent = drive.list_files(
        token,
        f"'{folder_id}' in parents and trashed = false and name contains 'chunk_'",
        "name,createdTime",
        order_by="createdTime desc",
        page_size=1,
    )
    if recent:
        say(f"ClawHark folder found. Newest recording: {recent[0]['name']} ({recent[0]['createdTime']}).")
    else:
        say("ClawHark folder found. No recordings in it yet.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--client-id", help="OAuth client id from the ClawHark phone app prompt")
    parser.add_argument("--client-secret", default="", help="OAuth client secret, if the prompt included one")
    parser.add_argument("--check", action="store_true", help="Only verify the saved credentials")
    args = parser.parse_args()
    path = drive.credentials_path()

    try:
        if args.check:
            return verify(drive.load_credentials())
        if not args.client_id:
            parser.error("--client-id is required (copy the command from the ClawHark phone app prompt)")

        code = request_code(args.client_id)
        say("ACTION NEEDED FROM THE USER")
        say(f"  1. Open {code.get('verification_url', 'https://www.google.com/device')}")
        say(f"  2. Enter the code: {code['user_code']}")
        say("  3. Sign in with the Google account the ClawHark watch uploads to, and approve.")
        say()
        say(f"Waiting for approval (the code is valid for {int(code.get('expires_in', 1800)) // 60} minutes)...")
        refresh_token = wait_for_approval(args.client_id, args.client_secret, code)
        save_credentials(path, args.client_id, args.client_secret, refresh_token)
        say(f"Saved credentials to {path} (readable only by you).")
        return verify(drive.load_credentials())
    except drive.DriveError as error:
        print(f"Error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
