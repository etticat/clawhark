# Security policy

## Reporting a vulnerability

Please report vulnerabilities through this repository's private GitHub Security Advisory flow. Do not open a public issue containing credentials, tokens, personal data, recordings, health data, device identifiers, or exploit details.

## Credential and evidence hygiene

- Never commit OAuth client secrets, refresh/access tokens, service-account JSON, signing keys, keystores, local property files, recordings, health exports, ADB evidence bundles, or raw diagnostic pulls.
- Use the checked-in example configuration files and keep populated copies at their documented ignored paths.
- Treat any credential that entered Git history as compromised: revoke or rotate it even after the history is rewritten.
- Run `gitleaks git --redact --no-banner .` before pushing. GitHub Actions repeats the full-history scan.

The app and its diagnostic tools must not log credentials, tokens, or audio contents.
