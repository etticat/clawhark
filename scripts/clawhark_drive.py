"""Shared Drive helpers for the agent-side ClawHark scripts. Standard library only.

Credentials live in CLAWHARK_CREDENTIALS or ~/.clawhark/credentials.json:
    {"client_id": "...", "client_secret": "", "refresh_token": "..."}
There is no ClawHark server: every request here goes to Google's OAuth or Drive API.
"""

from __future__ import annotations

import json
import os
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

TOKEN_URL = "https://oauth2.googleapis.com/token"
DRIVE_API = "https://www.googleapis.com/drive/v3"
DRIVE_UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
FOLDER_NAME = "ClawHark"
FOLDER_MIME = "application/vnd.google-apps.folder"


class DriveError(RuntimeError):
    pass


def credentials_path() -> Path:
    return Path(os.environ.get("CLAWHARK_CREDENTIALS", "~/.clawhark/credentials.json")).expanduser()


def load_credentials() -> dict:
    path = credentials_path()
    if not path.is_file():
        raise DriveError(f"No credentials at {path}. Run scripts/agent_setup.py first.")
    creds = json.loads(path.read_text(encoding="utf-8"))
    if not creds.get("client_id") or not creds.get("refresh_token"):
        raise DriveError(f"{path} needs client_id and refresh_token. Run scripts/agent_setup.py again.")
    return creds


def post_form(url: str, fields: dict) -> tuple[int, dict]:
    """POST a form and return (status, parsed JSON body). OAuth errors arrive as JSON with 4xx."""
    data = urllib.parse.urlencode({k: v for k, v in fields.items() if v}).encode()
    request = urllib.request.Request(url, data=data, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.loads(response.read() or b"{}")
    except urllib.error.HTTPError as error:
        body = error.read()
        try:
            return error.code, json.loads(body or b"{}")
        except json.JSONDecodeError:
            return error.code, {"error": body.decode("utf-8", "replace")[:200]}
    except (urllib.error.URLError, OSError) as error:
        raise DriveError(f"Cannot reach Google ({getattr(error, 'reason', error)}). Check the network and retry.")


def access_token(creds: dict) -> str:
    status, body = post_form(
        TOKEN_URL,
        {
            "client_id": creds["client_id"],
            "client_secret": creds.get("client_secret", ""),
            "refresh_token": creds["refresh_token"],
            "grant_type": "refresh_token",
        },
    )
    if status != 200 or "access_token" not in body:
        detail = body.get("error_description") or body.get("error") or f"HTTP {status}"
        raise DriveError(
            f"Google rejected the saved credentials ({detail}). "
            "Access may have been revoked; run scripts/agent_setup.py again."
        )
    return body["access_token"]


def api(token: str, method: str, url: str, body: bytes | None = None, content_type: str | None = None) -> dict:
    request = urllib.request.Request(url, data=body, method=method)
    request.add_header("Authorization", f"Bearer {token}")
    if content_type:
        request.add_header("Content-Type", content_type)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return json.loads(response.read() or b"{}")
    except urllib.error.HTTPError as error:
        raise DriveError(f"Drive {method} failed: HTTP {error.code} {error.read().decode('utf-8', 'replace')[:300]}")
    except (urllib.error.URLError, OSError) as error:
        raise DriveError(f"Cannot reach Google Drive ({getattr(error, 'reason', error)}). Check the network and retry.")


def list_files(token: str, query: str, fields: str, order_by: str | None = None, page_size: int = 100) -> list[dict]:
    params = {"q": query, "fields": f"files({fields})", "pageSize": str(page_size)}
    if order_by:
        params["orderBy"] = order_by
    return api(token, "GET", f"{DRIVE_API}/files?{urllib.parse.urlencode(params)}").get("files", [])


def find_folder(token: str) -> str | None:
    """The ClawHark folder this OAuth client can see. Newest wins, matching the watch."""
    folders = list_files(
        token,
        f"name = '{FOLDER_NAME}' and mimeType = '{FOLDER_MIME}' and trashed = false",
        "id,modifiedTime",
        order_by="modifiedTime desc",
    )
    return folders[0]["id"] if folders else None
