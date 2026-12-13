# Security policy

## Scope

Security reports are welcome for issues affecting:

- Local model, chat or attachment confidentiality.
- App-private file handling and deletion.
- Room database migrations or backup/import.
- Prompt injection through retrieved documents.
- JNI/native memory safety.
- Model/projector file validation.
- Permission handling and offline guarantees.
- Build and release integrity.

## Reporting

Please do not publish exploit details, private files, chat logs, credentials or personal information in a public issue.

Use GitHub's **Report a vulnerability** flow for this repository when private vulnerability reporting is enabled. If it is unavailable, contact the repository owner through their GitHub profile and request a private channel before sharing technical details.

## Response expectations

This is a volunteer development fork. A report is not a promise of a particular response time or a guarantee that a fix can be released. Include the affected commit, Android version, device class, reproduction steps and a minimal log excerpt with sensitive data removed.

## Privacy baseline

The app's offline-first design is intentional. Do not add INTERNET, ACCESS_NETWORK_STATE or ACCESS_WIFI_STATE permissions, remote telemetry, cloud inference or remote model fetching without a separate design review and an explicit user-controlled opt-in.
