#!/usr/bin/env python3
"""Publish an Agent Face payload to ClawHark/agent_face.json in the user's Drive.

The watch downloads that file (about every 30 minutes, or immediately when the user taps
"Sync face" in the phone app) and shows it on the ClawHark watch face.

Build and validate the payload first; the watch rejects anything off-contract:

    python3 skills/clawhark-watch/scripts/agent_face_payload.py \\
        --headline "Standup 10:00" --message "Leave by 9:40" \\
        --watchface-line "Standup" --watchface-line "10:00" --watchface-line "Leave 9:40" \\
        --priority normal --priority-reason "calendar reminder" --feedback-key standup-reminder \\
        > /tmp/agent_face.json
    python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file /tmp/agent_face.json --strict
    python3 scripts/publish_face.py /tmp/agent_face.json

Standard library only. Uses the credentials written by scripts/agent_setup.py.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import clawhark_drive as drive  # noqa: E402

FACE_NAME = "agent_face.json"


def multipart(metadata: dict, content: bytes) -> tuple[bytes, str]:
    boundary = "clawhark-face-boundary"
    body = (
        f"--{boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
        f"{json.dumps(metadata)}\r\n--{boundary}\r\nContent-Type: application/json\r\n\r\n"
    ).encode() + content + f"\r\n--{boundary}--\r\n".encode()
    return body, f"multipart/related; boundary={boundary}"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("payload", type=Path, help="Validated agent_face.json to publish")
    args = parser.parse_args()

    try:
        content = args.payload.read_bytes()
        json.loads(content)  # refuse to publish something that is not JSON at all
    except (OSError, json.JSONDecodeError) as error:
        print(f"Error: cannot read payload: {error}", file=sys.stderr)
        return 1

    try:
        token = drive.access_token(drive.load_credentials())
        folder_id = drive.find_folder(token)
        if not folder_id:
            raise drive.DriveError("No ClawHark folder visible. Has the watch uploaded anything yet?")
        existing = drive.list_files(
            token, f"'{folder_id}' in parents and name = '{FACE_NAME}' and trashed = false", "id"
        )
        if existing:
            # Update in place so the watch keeps one stable file to track.
            drive.api(
                token,
                "PATCH",
                f"{drive.DRIVE_UPLOAD_API}/files/{existing[0]['id']}?uploadType=media",
                body=content,
                content_type="application/json",
            )
            print(f"Updated {drive.FOLDER_NAME}/{FACE_NAME}.")
        else:
            body, content_type = multipart({"name": FACE_NAME, "parents": [folder_id]}, content)
            drive.api(token, "POST", f"{drive.DRIVE_UPLOAD_API}/files?uploadType=multipart", body=body, content_type=content_type)
            print(f"Created {drive.FOLDER_NAME}/{FACE_NAME}.")
        print("The watch picks it up within about 30 minutes, or right away via Sync face in the phone app.")
        return 0
    except drive.DriveError as error:
        print(f"Error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
