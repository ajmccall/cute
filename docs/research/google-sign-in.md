# Google sign-in: libraries, setup and server-side verification

Research for [#143](https://github.com/ajmccall/cute/issues/143), part of the player
sign-in map in [#142](https://github.com/ajmccall/cute/issues/142). It answers
which client libraries this repo's toolchain needs, what Google Cloud setup they
imply, and how the Node service verifies a Google ID token with no new
dependency.

Everything here was checked on 2026-12-14 against the machine this repo is built
on: Xcode 27.2 (27B52) with the iPhoneSimulator 27.2 SDK, and Node 26.14 for the
server-side experiment. The service itself targets Node.js 24 LTS
(`docs/online-game-service.md`). Claims I could not settle from a primary source
or a run carry a confidence note.

## Summary

- **iOS:** `GoogleSignIn-iOS` 10.1.0 through Swift Package Manager, product
  `GoogleSignIn` (plus `GoogleSignInSwift` for the SwiftUI button). It builds for
  the iOS simulator with Xcode 27 and sign-in runs through
  `ASWebAuthenticationSession`. No paid Apple Developer Program membership is
  involved, but the app needs an Apple-issued signing identity — a free personal
  team — or Google Sign-In's keychain save fails. See the keychain finding below,
  which is the one surprise in this note.
- **Android:** `androidx.credentials` with Google ID, not `play-services-auth`.
  Google removed the Google Sign-In APIs from `play-services-auth` 22.0.0.
  Use `credentials` and `credentials-play-services-auth` 1.6.0 with
  `googleid` 1.2.1.
- **Google Cloud:** one project, audience External, publishing status Testing.
  Two client IDs are required (iOS and web) and an Android one is required per
  signing certificate. For `openid` `email` `profile` only, testers do not need
  to be test users, there is no app review, and no billing account.
- **Server:** verify the ID token locally against Google's JWKS with
  `node:crypto`; `createPublicKey({format: 'jwk'})` plus `verify` covers it. No
  npm package is needed.

## 1. iOS

### Library and version

| Item | Value |
|---|---|
| Swift package | `https://github.com/google/GoogleSignIn-iOS`, product `GoogleSignIn` (SwiftUI button: `GoogleSignInSwift`) |
| Current release | **10.1.0**, published 2026-10-23 |
| Manifest | `Package.swift`, `swift-tools-version:6.0`, platforms iOS 15 / macOS 12 |
| Distribution | Swift Package Manager only; CocoaPods trunk became read-only on 2026-12-02 |

Sources: the release list at
[github.com/google/GoogleSignIn-iOS/releases](https://github.com/google/GoogleSignIn-iOS/releases)
(10.1.0 on 2026-10-23, 10.0.0 on 2026-09-04, 9.2.0 on 2026-06-15), and the
`Package.swift` and `CHANGELOG.md` in the 10.1.0 tag. `CHANGELOG.md` for 9.1.0
records "Add support for Swift 6" and for 10.0.0 records the minimum
deployment target rising to iOS 15; 10.0.0 also adds non-blocking Xcode 27
preview jobs to CI.

Ambiguity to flag: Google's own get-started page,
[Get started with Google Sign-In for iOS and macOS](https://developers.google.com/identity/sign-in/ios/start-integrating)
(last updated 2026-11-18), still names **9.0.0** as the Swift Package version.
The GitHub releases are authoritative and the page is stale. Confidence: high
for 10.1.0, because the tag exists and builds.

I built the package for the simulator with the toolchain this repo uses:

```sh
DEVELOPER_DIR=/Applications/Xcode-27.2.0.app xcodebuild \
  -scheme GoogleSignIn -destination 'generic/platform=iOS Simulator' build
```

`** BUILD SUCCEEDED **`, compiling against `iPhoneSimulator27.2.sdk` for
`arm64-apple-ios15.0-simulator` and `x86_64`. Dependency resolution picked
AppAuth 3.1.0, GTMAppAuth 6.1.0, AppCheck 12.1.0 and GTMSessionFetcher 5.3.1.

### Info.plist and URL scheme

From the get-started page above:

- `GIDClientID` — the **iOS-type** OAuth client ID whose bundle ID is
  `md.alasdair.cute`.
- `CFBundleURLTypes` → `CFBundleURLSchemes` — the **reversed client ID**, the
  client ID with its dot-delimited fields reversed, that is
  `com.googleusercontent.apps.<number>-<suffix>`. The Cloud console shows this
  value as "iOS URL scheme" on the client.
- `GIDServerClientID` — the **web** client ID, needed to get an ID token for a
  backend. `GIDConfiguration.serverClientID` documents that this value "will be
  returned as the `audience` property of the OpenID Connect ID token".
- Optional: `GIDHostedDomain`, `GIDOpenIDRealm`.

No `LSApplicationQueriesSchemes` entry and no keychain access group are
documented as required for this flow.

### ASWebAuthenticationSession

Yes, it is involved. The chain in 10.1.0 is
`GIDSignIn.m` → `[OIDAuthorizationService presentAuthorizationRequest:…]`
(`GIDSignIn.m:857`) → AppAuth's `OIDAuthorizationService+IOS`, whose default
agent is `OIDExternalUserAgentIOS` → `ASWebAuthenticationSession`. AppAuth
3.1.0's `Sources/AppAuth/iOS/OIDExternalUserAgentIOS.m` allocates
`ASWebAuthenticationSession` and sets
`prefersEphemeralWebBrowserSession`. Apple's
[ASWebAuthenticationSession](https://developer.apple.com/documentation/authenticationservices/aswebauthenticationsession)
reference (fetched 2026-12-14) describes the flow: "In iOS, the browser is a
secure, embedded web view", and the session "ensures that only the calling app's
session receives the authentication callback, even when more than one app
registers the same callback URL scheme". Practical consequences: the Google
consent page appears in a system browser sheet, not in the app's own web view,
and the callback arrives through the reversed-client-ID URL scheme.

### Simulator, and whether a paid account is needed

Sign-in is not restricted to a physical device: the SDK detects and logs the
simulator as a first-class environment (`kAppleEnvironmentIOSSimulator =
@"ios-sim"` in `GIDSignInPreferences.m`), and the simulator exposes Safari
services for `ASWebAuthenticationSession`. Nothing in the flow needs the App
Store, TestFlight or a paid Apple Developer Program membership, and no
provisioning profile is involved: Apple's
[TN3125](https://developer.apple.com/documentation/technotes/tn3125-inside-code-signing-provisioning-profiles)
puts provisioning profiles on code that runs on Apple platforms other than
macOS, while a simulator build runs on the Mac and is signed ad hoc.

**The surprise: Google Sign-In fails on the simulator if the app has no keychain
entitlement, and an ad-hoc simulator build with no signing team has none.**
Three facts combine:

1. Google's get-started page states the app "must be signed with a certificate
   issued by Apple … in order to store credentials using Keychain".
2. `GIDSignIn.m` saves the auth state after the browser flow and, if the save
   fails, ends the sign-in with `kGIDSignInErrorCodeKeychain` (`-2`):
   `saveAuthState:` returning false sets that error (`GIDSignIn.m:1153`), so
   `GIDSignIn.sharedInstance.currentUser` is never set.
3. Measured here: a minimal UIKit app installed in an iOS 27.2 simulator with an
   ad-hoc signature and **no** entitlements gets `errSecMissingEntitlement`
   (`-34018`) from `SecItemAdd` and `SecItemCopyMatching`. Re-signed with a
   `com.apple.application-identifier` entitlement, the same app returns `0` for
   both and reads its value back. This repo's own `ios/Cute` builds for the
   simulator today with `Signature=adhoc`, `TeamIdentifier=not set` and no
   entitlements at all.

So the iOS beta needs an Apple signing identity selected for the target — a free
personal team, not a paid membership — which
in Xcode means signing in with any Apple ID and choosing the free personal team;
that is what puts `com.apple.application-identifier` into the build. Confidence:
medium-high. I measured the entitlement effect directly, but I could not measure
a personal-team build here (no Apple ID is signed into this machine's Xcode), so
the last step is inference from Xcode's signing model. The check is one command:

```sh
codesign -d --entitlements - <DerivedData>/Build/Products/Debug-iphonesimulator/Cute.app
```

If `com.apple.application-identifier` is listed, Google Sign-In's keychain save
will work on the simulator. If it is not, expect error `-2`.

## 2. Android

### Credential Manager, not play-services-auth

`play-services-auth` is no longer an option:

- [Google Play services release notes](https://developers.google.com/android/guides/releases),
  2026-08-26: "The latest update to play-services-auth includes the following
  changes: Removed the APIs related to Google Sign-in. Use Android Credential
  Manager instead." — `com.google.android.gms:play-services-auth:22.0.0`.
- 2024-04-16, `21.1.0`: deprecated the APIs for One Tap, password saving and the
  Sign-in with Google button.
- [Integrate Google Sign-In into your Android app](https://developer.android.com/identity/legacy/gsi/legacy-sign-in):
  "The Google Sign-In for Android API is outdated and no longer supported … migrate
  your Sign in with Google implementation to Credential Manager today."

`play-services-auth` still ships `AuthorizationClient`, which
[About Sign in with Google](https://developer.android.com/identity/sign-in/credential-manager-siwg)
points at for "authorization actions needed to access data stored in a Google
Account, such as data stored in Google Drive". This feature needs none.

### Versions that fit minSdk 36 / compileSdk 37 / Java 21

| Artifact | Version | Notes |
|---|---|---|
| `androidx.credentials:credentials` | **1.6.0** (2026-04-08) | `minSdkVersion 23`, `minCompileSdk 35`, `minAndroidGradlePluginVersion 8.6.0` |
| `androidx.credentials:credentials-play-services-auth` | **1.6.0** | same metadata; the Play services provider |
| `com.google.android.libraries.identity.googleid:googleid` | **1.2.1** | `minSdkVersion 24`; its POM depends on `androidx.credentials:credentials:1.6.0` |

These fit the app's `minSdk = 36`, `compileSdk` release 37 minor 2, AGP 9.5.2,
`JavaVersion.VERSION_21` and `jvmToolchain(21)`: every minimum is below what the
build already sets, and `minCompileSdk 35` is satisfied by 37.

Source for the numbers: the AARs' `AndroidManifest.xml` and
`META-INF/com/android/build/gradle/aar-metadata.properties`, and `googleid`'s
POM, fetched from `dl.google.com/android/maven2` on 2026-12-14. Release dates
from the [androidx Credentials release notes](https://developer.android.com/jetpack/androidx/releases/credentials).

Ambiguity to flag: Google's
[Implement Sign in with Google](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation)
(last updated 2026-12-04) pins `androidx.credentials:credentials:1.7.0-alpha03`.
The latest stable line is 1.6.0 and `googleid` 1.2.1 is built against 1.6.0, so
use 1.6.0. The 1.7.0 alpha notes add "multiple credentials" to
`GetCredentialResponse` and context swapping, neither of which sign-in needs.
`GetGoogleIdOption` and `GetSignInWithGoogleOption` come from the `googleid`
artifact, not from `credentials` (verified by listing
`googleid-1.2.1/classes.jar`: `com/google/android/libraries/identity/googleid/GetGoogleIdOption.class`
and `GetSignInWithGoogleOption.class`), so the alpha pin does not gate the flow.

### The sign-in request

From the implement page: `GetGoogleIdOption` for the bottom sheet
(`setFilterByAuthorizedAccounts(true)`, `setServerClientId(WEB_CLIENT_ID)`,
`setAutoSelectEnabled(true)`, `setNonce(...)`) and `GetSignInWithGoogleOption`
for the button flow, both through `CredentialManager.getCredential`. A
`NoCredentialException` on the filtered request means "no previously authorised
account on this device", which the page answers by retrying with
`setFilterByAuthorizedAccounts(false)`. The response is a `CustomCredential` of
type `GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL`, converted with
`GoogleIdTokenCredential.createFrom`, or `GoogleIdTokenParsingException` if the
`googleid` library is too old.

The page also recommends both surfaces: the bottom sheet, and a persistent
button for when the sheet is dismissed, there is no account on the device, or an
account needs re-authentication. Signing out calls `clearCredentialState()`.

Sign-in works on Android 4.4 (API 19) and higher per
[About Sign in with Google](https://developer.android.com/identity/sign-in/credential-manager-siwg)
(last updated 2026-12-07), well below `minSdk 36`.

### Client registration: package name and SHA-1

From [Manage OAuth Clients](https://support.google.com/cloud/answer/15549257)
(Google Auth Platform console help, fetched 2026-12-14), the Android client type:
"You need to specify your Android app's package name and SHA1 fingerprint", then

```sh
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey
```

with password `android` for the debug keystore. So the Android client is keyed on
`md.alasdair.cute` plus the SHA-1 of the certificate that signed the installed
APK.

**What breaks when the debug keystore differs per machine:** a debug keystore is
generated per machine at `~/.android/debug.keystore`, so each machine signs its
debug build with a different certificate and therefore a different SHA-1. The
registered Android client only matches the fingerprint it was created with, so a
build from another machine presents an unknown (package, certificate) pair to
Google Play services and the Google ID request cannot be satisfied for it. Two
workable answers: register one Android OAuth client per machine's debug SHA-1 in
the same project (fast, and works with the emulator the way the beta runs), or
commit a shared debug keystore and point the build at it. Confidence: medium for
the exact failure surface. Google documents the registration, and the console
help shows fingerprints are what an Android client holds, but the Credential
Manager troubleshooting page
([Troubleshoot common Credential Manager errors](https://developer.android.com/identity/sign-in/credential-manager-troubleshooting-guide),
fetched 2026-12-14) does not name a fingerprint mismatch among its error causes.
The first symptom would likely be `NoCredentialException` ("No matching
credentials found") or a Play services `DEVELOPER_ERROR`/`10`, and the way to
settle it is to try a build whose SHA-1 is registered and one whose SHA-1 is not.

### Emulator notes

- The shared emulator `cute-api36` is the `google_apis` arm64 image, not a
  Play Store image: `~/.android/avd/cute-api36.avd/config.ini` has
  `PlayStore.enabled=no` and
  `image.sysdir.1=system-images/android-36/google_apis/arm64-v8a/`. Google
  Play services is what serves the Google ID request
  (`credentials-play-services-auth`), so the AVD needs a Google Play services
  build new enough for Credential Manager plus a Google account added on the
  device. If sign-in misbehaves there, the first thing to try is a
  `google_apis_playstore` API 36 AVD, which changes nothing about accounts or
  cost.
- The troubleshooting page records a real emulator issue: `getCredential()` with
  `GetGoogleIdOption` throws `TransactionTooLargeException` when several Google
  accounts are on the device, fixed in Google Play services 24.40 and later.

## 3. Google Cloud

### Audience and publishing status

From [Manage App Audience](https://support.google.com/cloud/answer/15549945)
(Google Auth Platform console help, fetched 2026-12-14):

- **External** projects are open to any Google Account; **Internal** needs a
  Cloud organisation; **Personal** mode "limit[s] authorization requests
  exclusively to the single Google Account that created the application" and
  cannot be switched to External later. Personal mode is therefore not a fit for
  a two-player beta, even though it is the least setup.
- **Testing**: "Projects configured with a publishing status of Testing are
  limited to up to 100 test users listed in the OAuth consent screen … A test
  user consumes a project's test user quota once added to the project."
  "Authorizations by a test user will expire seven days from the time of
  consent."
- The exception that matters here, quoted in full: "The only exception to this
  behavior is if your app requests a subset of the following: name, email
  address, and user profile (through the userinfo.email, userinfo.profile,
  openid scopes or their OpenID Connect equivalents). For such requests, your
  users do not need to be in the trusted user list, they will not see a warning
  message, and their authorizations will not expire after 7 days. If your app
  uses Sign in with Google to authenticate users then this exception also
  applies."

So for `openid` `email` `profile`, the testers need not be listed, they see no
unverified-app warning, and nothing expires after seven days.

That page ties the unverified-app screen and the project-wide user cap to
sensitive or restricted scopes: "The user cap limits the number of users that
can grant permission to your app when requesting unapproved sensitive or
restricted scopes", capped at "100 new users in total, after the app presents the
unverified app screen", and "If your users are seeing the 'unverified app'
screen, it is because your OAuth request includes additional scopes that haven't
been approved." `openid`, `email` and `profile` are not in that set, so neither
the screen nor the cap applies to this sign-in.

### App review, brand verification, billing

- [Manage OAuth App Branding](https://support.google.com/cloud/answer/10311615)
  (fetched 2026-12-14): "Verification is not required if your app is configured
  with a user type of Personal or Internal, or while its publishing status is
  set to Testing." Brand verification only decides whether the app name and logo
  are shown on the consent screen: "Without verification, only your application
  domain will be visible to users."
- No billing account: nothing in the Google Auth Platform setup path asks for
  one, and the flow makes no billable API calls — the app receives an ID token
  from Google's OAuth endpoint and the service only fetches the public JWKS.
  Confidence: high but by absence; the console help and Google Identity pages
  describe no charge or billing requirement for OAuth clients or ID tokens.

### Exactly which client IDs

| Client type | Keyed on | Used for |
|---|---|---|
| **iOS** | Bundle ID `md.alasdair.cute` | `GIDClientID` in `Info.plist`; its reversed form is the URL scheme |
| **Web application** | nothing (public client) | `GIDServerClientID` on iOS and `setServerClientId(...)` on Android; it is the `aud` the service checks |
| **Android** | Package `md.alasdair.cute` + SHA-1 of the signing certificate | One per signing certificate: each debug keystore, and the release key later |

The web client is the one that makes the two platforms comparable: with
`GIDServerClientID` set on iOS and `setServerClientId` on Android, both ID tokens
carry the web client ID as `aud`, so the service compares `aud` against a single
value. If the iOS app omits `GIDServerClientID`, its token's `aud` is the iOS
client ID instead.

## 4. Server-side verification from Node with no new dependency

### What Google publishes

- Discovery document, `https://accounts.google.com/.well-known/openid-configuration`
  (fetched 2026-12-14): `"issuer": "https://accounts.google.com"`,
  `"jwks_uri": "https://www.googleapis.com/oauth2/v3/certs"`,
  `"id_token_signing_alg_values_supported": ["RS256"]`.
- The JWKS itself returned two keys, each `kty: RSA`, `alg: RS256`, `use: sig`,
  with a `kid`, and `n`/`e` for 2048-bit moduli, and
  `cache-control: public, max-age=23609, must-revalidate, no-transform`
  with an `age` header.

The ID token verification rules, from
[Validate an ID token](https://developers.google.com/identity/protocols/oauth2/openid-connect#validatinganidtoken)
and
[Authenticate with a backend server](https://developers.google.com/identity/sign-in/ios/backend-auth)
(last updated 2026-11-18):

- signature from the key at the discovery document's `jwks_uri`;
- `iss` equal to `https://accounts.google.com` or `accounts.google.com`;
- `aud` equal to one of the app's client IDs — here the web client ID;
- `exp` not passed;
- on `nonce`: present it "only once" and compare it to the value your app sent
  for that attempt (An ID token's `nonce` claim is "The value of the nonce
  supplied by your app in the authentication request. You should protect against
  replay attacks by presenting this value only once").
- Use `sub` as the stable user identifier, not `email`, which a user can change.

Key rotation: "These keys are regularly rotated; examine the Cache-Control header
in the response to determine when you should retrieve them again", and, for
local validation, "Since Google changes its public keys only infrequently, you
can cache them using the cache directives of the HTTP response". Both pages call
`https://oauth2.googleapis.com/tokeninfo` a debugging aid only: "Requests to the
debugging endpoint may be throttled or otherwise subject to intermittent errors."

### node:crypto is enough

Measured on Node 26.14, the local toolchain. The server runs Node.js 24, whose
[`crypto` reference](https://nodejs.org/docs/latest-v24.x/api/crypto.html) lists
`'jwk'` among the formats `createPublicKey` accepts for RSA, so the same code
runs there:

```
$ node -e "createPublicKey from a Google JWKS entry..."
943a3a5d7d919625a454e489b75c29adab57acba RS256 sig rsa 2048
9e7b714e8bfb4ef03bac2570eb322bfb7d686ee9 RS256 sig rsa 2048
```

Both live Google keys import as RSA keys, and a locally signed RS256 JWT
verified `true` through `createPublicKey({key: jwk, format: 'jwk'})` plus
`verify('RSA-SHA256', Buffer.from(h + '.' + p), key, Buffer.from(sig, 'base64url'))`.
So the shape of the service code is:

1. split the token into three base64url parts, decode header and payload;
2. take `header.kid`, look it up in a cached key set;
3. on a miss, fetch `https://www.googleapis.com/oauth2/v3/certs` once, keep the
   response's keys with the time its `Cache-Control` allows, and retry the
   lookup — a miss after a refetch is a rejection, not an error to retry
   forever;
4. reject unless `header.alg` is `RS256`;
5. verify the signature over `header.payload`;
6. check `iss`, `aud`, `exp` and `nonce`, allowing a small clock skew.

What this leaves to write by hand is small and well understood, but it is
security-sensitive code paths in one place: base64url decoding, algorithm
pinning, the key cache and its fetch failure handling, and the clock-skew
window. An npm JWT library would do steps 1 to 5. The recommendation is
`node:crypto`, consistent with `server/src/store.ts` already using `node:crypto`
for hashing, provided the cache and failure behaviour get the service's usual
HTTP-boundary tests.

Two boundary notes for the service: send the ID token in a POST body over the
existing HTTPS listener, never in a URL ("Requests and responses never put
secrets in URLs" in `docs/online-game-service.md`), and do not log it. The nonce
belongs to one sign-in attempt: the app generates it, keeps it while the request
is in flight, and the service compares it and refuses a token whose nonce it has
already accepted.

## 5. What would force a change to the plan

Nothing here demands money, a physical phone, a public domain or app review:

| Candidate blocker | Verdict |
|---|---|
| Funded Cloud billing account | Not needed; the flow calls no billable API |
| Paid Apple Developer Program | Not needed; the simulator needs an Apple ID's free personal team at most, and that team's signing is what gives the app a keychain entitlement |
| App review or OAuth verification | Not while publishing status is Testing, and not at all for `openid` `email` `profile` |
| Public HTTPS domain with a verified certificate | Not needed: native clients use the reversed-client-ID scheme, not a redirect URI |
| Physical Android phone | Not needed: the emulator is enough, given Google Play services and a Google account on the AVD |
| Physical iPhone | Not needed: an iOS simulator runs the whole flow |

What does change the plan is narrower, and each item is a small piece of setup
rather than a decision:

- **An Apple signing identity for the iOS target.** Without `com.apple.application-identifier`
  in the build, Google Sign-In ends with error `-2` after the browser step.
  Choosing a free personal team in Xcode is the ordinary answer.
- **A Google Cloud project the product owner owns**, with the iOS, web and
  Android client IDs, and the Android client ID recreated for each machine that
  builds a debug APK.
- **A Google account on the Android emulator**, and Play services new enough for
  Credential Manager; `cute-api36` is a `google_apis` image without the Play
  Store.

## Confidence and open questions

| Claim | Confidence | Basis |
|---|---|---|
| GoogleSignIn-iOS 10.1.0 is current and builds for iOS 26/27 simulators | High | GitHub releases, `Package.swift`, local `xcodebuild` |
| Sign-in uses ASWebAuthenticationSession | High | AppAuth 3.1.0 source and `GIDSignIn.m` call path |
| Simulator without a signing team fails at the keychain step (`-2`) | Medium-high | `SecItemAdd` returned `-34018` for an unsigned-entitlements simulator app and `0` with `com.apple.application-identifier`; the personal-team build itself is untested here |
| Credential Manager 1.6.0 + `googleid` 1.2.1 fit minSdk 36 / compileSdk 37 / Java 21 | High | AAR metadata and POM read from `dl.google.com` |
| `play-services-auth` no longer offers Google Sign-In | High | Play services release notes 2026-08-26 |
| Testers need not be listed for `openid` `email` `profile`, no review, no billing | High | Google Auth Platform console help; billing by absence |
| A per-machine debug SHA-1 mismatch is what breaks the Android flow | Medium | Registration is documented; the failure surface is not |
| `node:crypto` alone verifies RS256 ID tokens | High | Live JWKS imported and an RS256 JWT verified locally; Node 24 has the same API |

Open questions worth a device check rather than more reading: the exact
Credential Manager error when the Android SHA-1 is not registered, and whether
the personal-team simulator build lists `com.apple.application-identifier`.

## Sources

Google Identity and Android, fetched 2026-12-14:

- [Get started with Google Sign-In for iOS and macOS](https://developers.google.com/identity/sign-in/ios/start-integrating) (last updated 2026-11-18)
- [Authenticate with a backend server (iOS)](https://developers.google.com/identity/sign-in/ios/backend-auth) (last updated 2026-11-18)
- [OpenID Connect, including Validate an ID token](https://developers.google.com/identity/protocols/oauth2/openid-connect)
- [Google Sign-In iOS release notes](https://developers.google.com/identity/sign-in/ios/release)
- [GoogleSignIn-iOS releases](https://github.com/google/GoogleSignIn-iOS/releases), and the 10.1.0 tag's `Package.swift`, `CHANGELOG.md` and sources
- [About Sign in with Google (Android)](https://developer.android.com/identity/sign-in/credential-manager-siwg) (last updated 2026-12-07)
- [Implement Sign in with Google (Android)](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation) (last updated 2026-12-04)
- [Troubleshoot common Credential Manager errors](https://developer.android.com/identity/sign-in/credential-manager-troubleshooting-guide)
- [Integrate Google Sign-In into your Android app (legacy)](https://developer.android.com/identity/legacy/gsi/legacy-sign-in)
- [androidx Credentials release notes](https://developer.android.com/jetpack/androidx/releases/credentials)
- [Google Play services release notes](https://developers.google.com/android/guides/releases)
- Artifact metadata from `https://dl.google.com/android/maven2`: `credentials` 1.6.0, `credentials-play-services-auth` 1.6.0, `googleid` 1.2.1

Google Auth Platform console help, fetched 2026-12-14:

- [Get started with the Google Auth Platform](https://support.google.com/cloud/answer/15544987)
- [Manage App Audience](https://support.google.com/cloud/answer/15549945)
- [Manage OAuth App Branding](https://support.google.com/cloud/answer/10311615)
- [Manage OAuth Clients](https://support.google.com/cloud/answer/15549257)

Apple, fetched 2026-12-14:

- [ASWebAuthenticationSession](https://developer.apple.com/documentation/authenticationservices/aswebauthenticationsession)
- [TN3125 Inside Code Signing: Provisioning Profiles](https://developer.apple.com/documentation/technotes/tn3125-inside-code-signing-provisioning-profiles)

Node.js, fetched 2026-12-14:

- [Node.js 24 `crypto` reference](https://nodejs.org/docs/latest-v24.x/api/crypto.html), for `'jwk'` key import

Live endpoints checked 2026-12-14:

- `https://accounts.google.com/.well-known/openid-configuration`
- `https://www.googleapis.com/oauth2/v3/certs`
