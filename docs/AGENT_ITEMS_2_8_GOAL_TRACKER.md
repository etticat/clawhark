# Agent Items 2–8 Acceptance Contract

This public tracker defines acceptance boundaries without embedding operator identity, device endpoints, account details, raw logs, health readings, recordings, or dated personal field notes. Machine-readable requirements remain authoritative in `skills/clawhark-watch/scripts/agent_field_proof_contract.py`.

## Field Proof Still Needed

A release candidate is complete only when a fresh, external evidence bundle demonstrates all of the following:

- Both supported watch families install the exact audited APK artifacts and report the expected package/component state.
- Continuous microphone capture survives the required soak with no unexplained evidence gap and no forbidden restart loop.
- Battery drain remains within the checked 16-hour target while normal face, health, logging, encoding, and adaptive sync behavior stays enabled.
- Transactional audio recovery excludes in-flight output, rejects corrupt containers, prevents partial or duplicate remote objects, and deletes local sources only after remote size and SHA-256 verification.
- Android background foreground-service rejection produces one latched outage and one actionable rearm notification, then clears only after recovery or explicit disablement.
- Health capability failures follow their classified retry policy, and high-rate callbacks are represented by transitions and bounded aggregates rather than duplicate log lines.
- Diagnostic segments are unique, immutable, acknowledged once, hash-chain validated, crash-recoverable, and complete across the requested date range; every intentional local eviction remains represented in the protected ledger.
- Agent Face rejects and quarantines unchanged invalid candidates while retaining the last valid presentation.
- Offline, metered, timeout, process-kill-during-encode, corrupt-container, and unchanged-invalid-payload simulations retain local data and produce causal evidence.
- The acceptance archive can be replayed independently from pinned inputs and hashes without access to mutable private operator files.

Field bundles are deliberately ignored by Git. Store them in the operator's protected evidence location and pass their paths to the verification scripts at runtime.
