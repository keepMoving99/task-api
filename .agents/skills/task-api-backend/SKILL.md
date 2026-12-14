---
name: task-api-backend
description: Work on this Spring Boot task API, especially dependency and package mismatches, startup failures, IDE deprecation warnings, Flyway changes, Web Push reminders, or Git submission failures.
---

# Task API Backend

Use this skill for changes and troubleshooting in this repository. Check the current `pom.xml` and the code in question first; version-specific notes below describe the current project and must be revisited if its Spring Boot version or dependencies change.

## Project-specific failure patterns

- The project currently uses Spring Boot 4.2.0 and Java 17. Boot 4 uses Jackson 3 packages such as `tools.jackson.core.*`. If Jackson imports or symbols are unresolved, compare imports with the resolved starter dependencies before adding a library; do not add Jackson 2 just to make old imports compile.
- For Jackson `TypeReference` in this codebase, let the target type infer generic arguments (`new TypeReference<>() {}`) instead of spelling out redundant explicit types flagged by IDE analysis.
- Resolve the first actionable compiler or startup error before chasing the many follow-on “cannot find symbol” messages. Check the parent/BOM version, starter, package name, and configuration together; avoid speculative dependency additions or suppressing diagnostics without a reason.
- This project uses Flyway for MySQL migrations and also has an H2 development schema. Add a new numbered migration for a schema change rather than rewriting a migration that may already have run, and keep the development schema aligned where it represents the same feature.

## Configuration and IDE warnings

When a warning marks a configuration property deprecated, confirm it against Spring Boot documentation for the version in `pom.xml`, then migrate to the stated replacement while preserving the old behavior. Do not delete proxy or security settings solely to silence a warning.

For the current Boot 4.2 setup, `server.forward-headers-strategy=framework` is replaced by:

```properties
server.request.header.forwarded.strategy=framework
```

See [deprecated application properties](https://docs.spring.io/spring-boot/appendix/deprecated-application-properties/) and the [Spring Boot 4.2 release notes](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes).

Treat IDE code-analysis warnings separately from compilation errors, Git commit hooks, and push/network failures. Fix straightforward source warnings (such as redundant generic arguments) instead of disabling inspections globally.

## Reminder push configuration

A backend scheduler can send a Web Push notification only while the backend process is running and VAPID keys and a valid stored browser subscription are available. Check the full path: configured key pair, secure origin/service worker, notification permission, subscription persistence, scheduled task, and browser/OS background delivery. A frontend timer alone cannot deliver after its page closes. Do not claim that closing a browser is supported until the target browser's background behavior has been confirmed. Use the authenticated `POST /api/push/test` endpoint to check whether the push service accepts a test message for the active browser subscription; a successful response confirms provider acceptance, not that the browser or operating system displayed it.

With `web-push` 5.1.2, `PushService.send` blocks on a future without an overall timeout. Bound connection, socket, and total wait time for both test sends and scheduled sends; surface timeout failures instead of leaving HTTP requests pending or allowing a push provider outage to occupy a scheduler thread indefinitely.

The Apache async client's synchronous execute can also spend time on DNS resolution before returning its future. Keep request creation and DNS inside an externally bounded operation, cancel the request on timeout, and reuse a managed HTTP client rather than constructing and closing one for every notification. For a local Windows proxy, configure `app.push.proxy-url` through the ignored user-level `%USERPROFILE%\.task-api\push.properties` file. Do not enable that proxy globally for database or application API traffic.

Do not treat a stored push subscription as proof of delivery. Keep visible-page reminder polling available as a delayed fallback for due reminders, and only mark a reminder sent after a push provider accepts it. Test notifications should identify the active browser subscription and distinguish provider acceptance from a Service Worker receipt.

Local VAPID keys are kept outside the repository in `~/.task-api/vapid.properties`; never print, copy into tracked files, or commit the private key. Preserve an existing key pair unless the user explicitly intends to rotate it, since subscribed clients must resubscribe after rotation.

## Git submission failures

Separate local commit failure from push failure. For SSL/network messages such as `SSL_ERROR_SYSCALL`, `errno 10053`, or a GitHub port 443 timeout, inspect the repository directory, `git status`, remote, branch, and network path before changing code. A successful browser login does not prove that Git's HTTPS transport can reach GitHub or that command-line credentials are configured. Never disable SSL verification or expose tokens/private keys as a workaround.
