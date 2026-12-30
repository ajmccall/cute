# Informational PR checks

[Informational PR checks](../.github/workflows/pr-checks.yml) reports failures on draft and ready pull requests. No job is a required status check. The workflow runs when a PR opens, reopens or receives new commits. It cancels an in-progress run when a new one replaces it. There is no separate push or scheduled run.

| Job | When selected | Standard runner and toolchain | Job timeout |
| --- | --- | --- | --- |
| Select checks | Every run. The job summary explains the selection, even on a docs-only PR. | `ubuntu-24.04` | 5 min |
| Service tests and typecheck | `server/` changes. | `ubuntu-24.04`, Node 24 (24.15 or newer within 24); `npm ci`, `npm test`, `npm run typecheck`. The tests run in Workers' own runtime, and need no Cloudflare account. | 5 min |
| Android JVM tests, ktlint and lint | `android/` changes. | `ubuntu-24.04`, JetBrains Runtime 21 and the image's Android SDK 37.2; `./gradlew --continue testDebugUnitTest ktlintCheck lintDebug`. | 20 min |
| iOS build and unit tests | `ios/` changes. | `xcode-27`, explicitly Xcode 27.0 with the iOS 27.0 simulator SDK and runtime; `xcodebuild test` on an iPhone 17 simulator, limited to `CuteTests`, with the opt-in real-service tests skipped. | 20 min |

The selection uses the full PR diff. Changes under `server/contract/` or to the workflow select all three suites. A job skipped because its inputs did not change is not a pass. A selected job fails if its setup or checks fail; a timeout is not a skip.

## Runner use

Cute is public and Actions is enabled. [GitHub does not charge for standard hosted runner compute on public repositories](https://docs.github.com/en/billing/concepts/product-billing/github-actions), so these jobs use none of the owner's included compute allowance. The workflow does not use larger runners, save dependency caches, or upload test artifacts. Recheck billing before changing repository visibility or using other runners.

The [Ubuntu 24.04 image inventory](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md) lists the Android 37.2 platform. CI installs JetBrains Runtime 21 with `actions/setup-java` so Gradle uses JBR, like the local build, without installing Android Studio on the runner. The [Xcode 27 image inventory](https://github.com/actions/runner-images/blob/main/images/macos/xcode-27-arm64-Readme.md) lists Xcode 27.0, the iOS 27.0 SDK and the iOS 27.0 runtime.

In the [14 December 2026 trial](https://github.com/ajmccall/cute/actions/runs/49332570468), all jobs passed without workflow-managed caches: selection **7 s**, service **31 s**, Android **3 min 45 s**, and iOS **8 min 21 s**. That is **12 min 44 s** of combined runner time on that run, with the suites running in parallel. The timeouts are upper bounds, not estimates. The [temporary failure probe](https://github.com/ajmccall/cute/actions/runs/49331854889) reported a failed service test, still ran typecheck, and skipped both app jobs.

To see actual use, open the PR's **Checks** tab or [Actions → Informational PR checks](https://github.com/ajmccall/cute/actions/workflows/pr-checks.yml). See each job's duration and its **Set up job** log for the actual image. For the same timings from a terminal:

```sh
gh run view <run-id> -R ajmccall/cute --json jobs --jq '.jobs[] | [.name, .conclusion, .startedAt, .completedAt] | @tsv'
```

## What a green run does not show

CI does not run Android instrumentation, `CuteUITests`, the opt-in live Google sign-in and lost-join device checks (`scripts/check-lost-join`, including its `--full-suite` private fixtures), or both apps against a shared service. The iOS job uses a simulator to run unit tests, not to check interaction. Service tests run in Workers' own runtime, one of them against an instance it serves over HTTPS, and do not replace real app-to-service checks. Follow [Interaction checks](testing.md), [Cute's scenarios](scenarios.md) and the [lost-join reply check](lost-join-reply-check.md) for the device, shared-service, and human accessibility checks.
