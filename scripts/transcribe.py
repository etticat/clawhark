#!/usr/bin/env python3
"""
ClawHark Transcription Pipeline

4-phase pipeline to turn watch recordings into speaker-diarized transcripts.

Usage:
    python3 transcribe.py 2026-02-28
    python3 transcribe.py 2026-02-28 --provider gemini

Phases:
    1. Whisper  — local speech detection, filter silent chunks
    2. Segment  — group chunks into conversations by time gaps
    3. Concat   — merge related chunks into conversation audio
    4. Diarize  — speaker-separated transcription (AssemblyAI or Gemini)

Requirements:
    - ffmpeg + ffprobe
    - whisper (pip install openai-whisper) OR faster-whisper
    - AssemblyAI API key (ASSEMBLYAI_API_KEY env var or ~/.openclaw/secrets/assemblyai_api_key)
      OR Gemini API key (GEMINI_API_KEY env var or ~/.openclaw/secrets/gemini_api_key)
"""

import argparse
import json
import os
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path

CHUNK_TIMESTAMP_RE = re.compile(r"chunk_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})")
AUDIO_PATTERNS = ("chunk_*.m4a", "chunk_*.wav", "chunk_*.aac")

def parse_chunk_time(path):
    match = CHUNK_TIMESTAMP_RE.search(path.stem)
    if not match:
        return None
    try:
        return datetime.strptime(match.group(1), "%Y-%m-%d_%H-%M-%S")
    except ValueError:
        return None

def audio_mime_type(path):
    suffix = path.suffix.lower()
    if suffix == ".m4a":
        return "audio/mp4"
    if suffix == ".aac":
        return "audio/aac"
    return "audio/wav"

def ffmpeg_concat_path(path):
    return str(path.absolute()).replace("\\", "\\\\").replace("'", "'\\''")

def get_recordings_dir():
    return os.environ.get("CLAWHARK_OUTPUT", os.path.expanduser("~/.clawhark/recordings"))

def get_transcripts_dir():
    return os.environ.get("CLAWHARK_TRANSCRIPTS", os.path.expanduser("~/.clawhark/transcripts"))

def get_secret(name, fallback_path):
    value = os.environ.get(name, "").strip()
    if value:
        return value

    try:
        path = Path(os.path.expanduser(fallback_path))
        if path.exists():
            return path.read_text(encoding="utf-8").strip()
    except OSError:
        pass

    return ""

def is_decodable_audio(path):
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(path)],
        capture_output=True, text=True
    )
    return result.returncode == 0

def phase1_detect_speech(date_dir, chunks):
    """Use whisper to detect which chunks have actual speech."""
    print(f"\n📝 Phase 1: Speech detection ({len(chunks)} chunks)")
    speech_chunks = []

    for chunk in chunks:
        # Quick check with whisper tiny model
        try:
            result = subprocess.run(
                ["whisper", str(chunk), "--model", "tiny", "--language", "en",
                 "--output_format", "json", "--output_dir", "/tmp/clawhark_whisper"],
                capture_output=True, text=True, timeout=30
            )
            json_out = Path(f"/tmp/clawhark_whisper/{chunk.stem}.json")
            if json_out.exists():
                data = json.loads(json_out.read_text())
                text = data.get("text", "").strip()
                if len(text) > 10:  # More than just noise
                    speech_chunks.append(chunk)
                    print(f"  ✅ {chunk.name}: {text[:60]}...")
                else:
                    print(f"  ⏭️  {chunk.name}: silent/noise")
                json_out.unlink()
        except (subprocess.TimeoutExpired, FileNotFoundError):
            # If whisper not available, include all chunks
            speech_chunks.append(chunk)

    print(f"  {len(speech_chunks)}/{len(chunks)} chunks have speech")
    return speech_chunks

def phase2_segment(chunks):
    """Group chunks into conversations based on time gaps."""
    print(f"\n🔗 Phase 2: Segmentation")
    if not chunks:
        return []

    conversations = []
    current = [chunks[0]]

    for i in range(1, len(chunks)):
        # Normal chunks are M4A; raw AAC-fallback snapshots are WAV with an extra suffix.
        prev_time = parse_chunk_time(chunks[i-1])
        curr_time = parse_chunk_time(chunks[i])
        if prev_time and curr_time:
            gap = (curr_time - prev_time).total_seconds()
        else:
            gap = 300  # Default 5min gap

        if gap > 600:  # >10 min gap = new conversation
            conversations.append(current)
            current = [chunks[i]]
            print(f"  📍 Gap of {gap/60:.0f}min → new conversation")
        else:
            current.append(chunks[i])

    conversations.append(current)
    print(f"  Found {len(conversations)} conversation(s)")
    return conversations

def phase3_concat(conversations, output_dir):
    """Concatenate chunks in each conversation into single audio files."""
    print(f"\n🔊 Phase 3: Concatenation")
    output_dir = Path(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    outputs = []

    for i, conv in enumerate(conversations):
        if len(conv) == 1:
            outputs.append(conv[0])
            continue

        output = output_dir / f"conversation_{i+1}.wav"
        filelist = output_dir / f"filelist_{i+1}.txt"
        normalized = []

        for j, chunk in enumerate(conv):
            normalized_chunk = output_dir / f"conversation_{i+1}_part_{j+1}.wav"
            subprocess.run([
                "ffmpeg", "-y", "-i", str(chunk), "-ac", "1", "-ar", "16000",
                "-c:a", "pcm_s16le", str(normalized_chunk)
            ], check=True, capture_output=True, text=True)
            normalized.append(normalized_chunk)

        with open(filelist, "w", encoding="utf-8") as f:
            for chunk in normalized:
                f.write(f"file '{ffmpeg_concat_path(chunk)}'\n")

        subprocess.run([
            "ffmpeg", "-y", "-f", "concat", "-safe", "0",
            "-i", str(filelist), "-ac", "1", "-ar", "16000",
            "-c:a", "pcm_s16le", str(output)
        ], check=True, capture_output=True, text=True)

        filelist.unlink()
        print(f"  Merged {len(conv)} chunks → {output.name}")
        outputs.append(output)

    return outputs

def transcript_section(index, audio_path, text):
    """Wrap one independently diarized audio file so speaker labels do not bleed across chunks."""
    timestamp = parse_chunk_time(Path(audio_path))
    if timestamp:
        title = timestamp.strftime("%Y-%m-%d %H:%M:%S")
    else:
        title = Path(audio_path).stem
    body = (text or "").strip()
    return f"## Conversation {index} - {title} - {Path(audio_path).name}\n\n{body}".rstrip()

def phase4_diarize(audio_files, transcript_path, provider="assemblyai"):
    """Speaker-diarized transcription."""
    print(f"\n🎙️ Phase 4: Diarization ({provider})")

    transcript_path = Path(transcript_path)
    transcript_path.parent.mkdir(parents=True, exist_ok=True)
    cache_dir = transcript_path.parent / ".transcribe-cache" / transcript_path.stem / provider
    cache_dir.mkdir(parents=True, exist_ok=True)

    sections = []

    for index, audio in enumerate(audio_files, start=1):
        cache_path = cache_dir / f"{audio.stem}.md"
        if cache_path.exists():
            print(f"  Reusing cached transcript: {audio.name}")
            text = cache_path.read_text(encoding="utf-8")
            sections.append(transcript_section(index, audio, text))
            continue

        print(f"  Transcribing: {audio.name}", flush=True)

        try:
            if provider == "assemblyai":
                text = _diarize_assemblyai(audio)
            elif provider == "gemini":
                text = _diarize_gemini(audio)
            else:
                text = f"Error: unknown provider: {provider}"
        except Exception as exc:
            text = f"Error transcribing {audio.name}: {type(exc).__name__}: {exc}"

        cache_path.write_text(text, encoding="utf-8")
        sections.append(transcript_section(index, audio, text))
        transcript_path.write_text("\n\n---\n\n".join(sections), encoding="utf-8")

    full_transcript = "\n\n---\n\n".join(sections)
    transcript_path.write_text(full_transcript, encoding="utf-8")
    print(f"\n✅ Transcript saved: {transcript_path}")
    return transcript_path

def _diarize_assemblyai(audio_path):
    """Transcribe with AssemblyAI Universal-3 + speaker diarization."""
    import requests

    api_key = get_secret("ASSEMBLYAI_API_KEY", "~/.openclaw/secrets/assemblyai_api_key")
    if not api_key:
        return "Error: ASSEMBLYAI_API_KEY not set and ~/.openclaw/secrets/assemblyai_api_key unavailable"

    headers = {"authorization": api_key}

    # Upload
    with open(audio_path, "rb") as f:
        upload = requests.post("https://api.assemblyai.com/v2/upload",
                             headers=headers, data=f)
    upload_data = upload.json()
    upload_url = upload_data.get("upload_url")
    if not upload_url:
        return f"Error: AssemblyAI upload failed: {json.dumps(upload_data)[:500]}"

    # Transcribe with diarization
    resp = requests.post("https://api.assemblyai.com/v2/transcript",
                        headers=headers,
                        json={"audio_url": upload_url, "speaker_labels": True})
    transcript_data = resp.json()
    transcript_id = transcript_data.get("id")
    if not transcript_id:
        return f"Error: AssemblyAI transcript request failed: {json.dumps(transcript_data)[:500]}"

    # Poll
    while True:
        result = requests.get(f"https://api.assemblyai.com/v2/transcript/{transcript_id}",
                            headers=headers).json()
        status = result.get("status")
        if status == "completed":
            break
        elif status == "error":
            return f"Error: {result.get('error', 'unknown')}"
        import time; time.sleep(3)

    # Format with speakers
    lines = []
    for utterance in result.get("utterances") or []:
        speaker = utterance.get("speaker", "?")
        text = utterance.get("text", "")
        start = (utterance.get("start") or 0) / 1000
        lines.append(f"**Speaker {speaker}** ({start:.0f}s): {text}")

    return "\n\n".join(lines) if lines else result.get("text", "No text")

def _diarize_gemini(audio_path):
    """Transcribe with Gemini multimodal."""
    api_key = get_secret("GEMINI_API_KEY", "~/.openclaw/secrets/gemini_api_key")
    if not api_key:
        return "Error: GEMINI_API_KEY not set and ~/.openclaw/secrets/gemini_api_key unavailable"

    import base64, requests

    with open(audio_path, "rb") as f:
        audio_b64 = base64.b64encode(f.read()).decode()

    resp = requests.post(
        f"https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key={api_key}",
        json={
            "contents": [{"parts": [
                {"inlineData": {"mimeType": audio_mime_type(audio_path), "data": audio_b64}},
                {"text": "Transcribe this audio with speaker diarization. Format as:\n**Speaker A** (timestamp): text\n\nIdentify different speakers and label them consistently."}
            ]}]
        }
    )

    result = resp.json()
    try:
        return result["candidates"][0]["content"]["parts"][0]["text"]
    except (KeyError, IndexError):
        return f"Error: {json.dumps(result)[:200]}"

def main():
    parser = argparse.ArgumentParser(description="ClawHark Transcription Pipeline")
    parser.add_argument("date", help="Date to transcribe (YYYY-MM-DD)")
    parser.add_argument("--provider", default="assemblyai", choices=["assemblyai", "gemini"],
                       help="Transcription provider (default: assemblyai)")
    parser.add_argument("--recordings", default=None, help="Recordings directory")
    parser.add_argument("--transcripts", default=None, help="Transcripts directory")
    args = parser.parse_args()

    recordings_dir = Path(args.recordings or get_recordings_dir())
    transcripts_dir = Path(args.transcripts or get_transcripts_dir())

    date_dir = recordings_dir / args.date
    if not date_dir.exists():
        print(f"No recordings found for {args.date} in {recordings_dir}")
        sys.exit(1)

    chunks = sorted(
        [chunk for pattern in AUDIO_PATTERNS for chunk in date_dir.glob(pattern)],
        key=lambda path: (parse_chunk_time(path) or datetime.max, path.name)
    )
    chunks = [chunk for chunk in chunks if is_decodable_audio(chunk)]
    if not chunks:
        print(f"No audio chunks found in {date_dir}")
        sys.exit(1)

    print(f"🎧 ClawHark Transcription Pipeline")
    print(f"   Date: {args.date}")
    print(f"   Chunks: {len(chunks)}")
    print(f"   Provider: {args.provider}")

    # Phase 1: Speech detection
    speech_chunks = phase1_detect_speech(date_dir, chunks)
    if not speech_chunks:
        print("\nNo speech detected in any chunks.")
        sys.exit(0)

    # Phase 2: Segment into conversations
    conversations = phase2_segment(speech_chunks)

    # Phase 3: Concatenate
    concat_dir = date_dir / "concat"
    audio_files = phase3_concat(conversations, concat_dir)

    # Phase 4: Diarize
    transcript_path = transcripts_dir / f"{args.date}-diarized.md"
    phase4_diarize(audio_files, transcript_path, args.provider)

if __name__ == "__main__":
    main()
