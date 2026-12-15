# Security Policy

## Reporting
This is a personal project. Until a public repository exists, report issues privately to the owner. Do not include real bank messages, account numbers or balances in reports — use redacted or synthetic samples.

## Design summary
- Database: SQLCipher (AES-256). Passphrase: 32 random bytes, wrapped by a non-exportable AES-256-GCM key in Android Keystore, stored in `noBackupFilesDir`.
- `allowBackup=false`; data extraction rules exclude all domains from cloud backup and device transfer.
- App lock: BiometricPrompt (`BIOMETRIC_STRONG` or device credential); auto-lock after a configurable time in background.
- `FLAG_SECURE` on by default (no screenshots, hidden in Recents); Recents thumbnails disabled on API 33+.
- OTP bodies are wiped at ingestion. Message text is treated as untrusted data and never executed.
- The assistant has read-only access through fixed tools; no raw SQL, no write path without explicit user action.
- Notifications are `VISIBILITY_PRIVATE` with a generic public version; no amounts by default.
- No third-party analytics/ads/tracking SDKs.

## Secrets
Signing keys (`*.jks`), `keystore.properties`, personal databases, backups, model weights and any real message exports are git-ignored and must never be committed. CI runs a secret scan on every push.
