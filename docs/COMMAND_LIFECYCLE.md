# Command Lifecycle

`created → queued → claimed → executing → succeeded | failed | uncertain | cancelled`.

- Every command uses a stable `commandId` and idempotency key.
- The UI shows Pending/Accepted/Running; it must not show success until a durable result acknowledgement is returned.
- On timeout, query command status by ID. Do not submit a second command blindly.
- Stop has priority and marks queued work cancelled when it is safe to do so.
- A command lease has an owner, expiry, and monotonically increasing fencing token. A worker whose lease has expired cannot persist results.
- A new profile or setting update is not an instruction to scan; settings save and scan start are separate commands.
