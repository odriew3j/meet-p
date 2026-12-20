# Security Policy

## Supported versions

Only the latest release and the `master` branch receive security fixes.

## Reporting a vulnerability

Please do not open a public issue. Use GitHub's private reporting: **Security > Report a vulnerability** on this repository. Include the affected component (server, web client), steps to reproduce and the impact. You will get an answer within a few days.

## Scope notes

Meet-P is a course project. Known limits: no authentication beyond a display name and room code, rooms are in memory, and media is not end-to-end encrypted (use HTTPS/WSS, see `docs/deployment.md`).
