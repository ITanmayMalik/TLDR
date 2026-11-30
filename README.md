# Bulletin for Android

Bulletin is a Kotlin and Jetpack Compose workspace for project notes, work items, group chats, direct messages, and encrypted secrets. The Android build uses application ID `com.tldr.workspace` and supports Android 9 and later.

## Build and test

Use Android Studio Rabbit 2 Patch 3 or a later compatible stable version and Android SDK 37.2. Select **app** and a device in Android Studio, then use **Run** or **Debug**. You can also run:

```powershell
.\gradlew.bat --warning-mode all :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

The Gradle daemon uses Java 25 as declared in `gradle/gradle-daemon-jvm.properties`. Gradle uses a matching local JDK or downloads one when needed.

The last command requires an emulator or test device. On the Projects screen, choose **Open demo workspace** for Project Apollo. Its sample vault password is `ApolloDemo!42`. The seed data is local and can be explored without credentials or connectivity.

## Android architecture

The `app` package owns screen routing and workspace orchestration. The `feature` packages organize account, overview, projects, notes, work, drafts, and vault code. Each feature keeps its screens and data operations in separate files. Unit and instrumentation test packages mirror the production code they cover.

- `core/design` contains shared Compose components and styling.
- `core/workspace` owns atomic commits, legacy workspace loading, and project snapshots assembled from each feature.
- `core/preferences` and `core/sync` manage appearance and account sync.
- The Android entry point, saved-state types, and Room schema classes retain their existing package names for upgrade compatibility.

The note editor opens directly to the document body. New written notes use the account's display name, and the Notes list shows their first line for easy browsing. Set a preferred name in **Account & settings**. Imported files retain their source title, and notes retain their original attribution after edits. Previously unattributed notes show **Author unknown**. **Home** offers search and project shortcuts. The fixed bottom navigation is **Home**, **Projects**, **All Works**, **Insights**, and **Chats**. **All Works** lists issues across projects, **Insights** shows status totals and assignments, and **Chats** has separate **Project Chats** and **Direct Messages** tabs. Rows open message threads directly; projects without an enabled chat are not listed. **New message** selects a teammate without opening a project folder. Recent issue changes remain on Home. Project tools use a compact **Notes / Work / Vault** tab row; account settings stay in the header.

In a project, open **Work** for the **Board**, **Backlog**, and **Reports** tabs. On the board, hold a card and drop it on a column or status filter. Open an issue to edit its description, assignee, priority, due date, labels, or sprint, and to add comments. Select a sprint under **Reports** for its daily open-issue count and ideal trend. The chart starts at the first known scope, retains same-day peaks before issues close, and stops at the sprint end.

Issue status and sprint changes appear immediately. **Undo** is available after the change saves, and a failed save restores the previous view. Local operation receipts are written atomically with edits so replaying the same key cannot duplicate a change.

- **UI:** Material 3 components, typed Navigation 3 destinations, and lifecycle-aware ViewModels. Appearance can follow the system or use an explicit Light or Dark setting. Compose hosts a native text selection view where exact UTF-16 anchors are required.
- **Data:** Hilt provides an account-scoped workspace repository. The repository serializes mutations and writes them via Room before syncing. The app migrates the original `workspace.json` and retains the source for recovery. Device appearance is saved in DataStore.
- **Notes and work:** Project and note search, folder paths, Markdown reading, selectable comments and replies, file import from DOCX/HTML/UTF-8 text/Markdown, and optional Android dictation. Backlog and sprint items support quick status changes, burndown charts, and device-populated bug reports from shared images or detected stack traces.
- **Vault:** The local envelope uses PBKDF2-HMAC-SHA256 with 600,000 iterations and AES-256-GCM with a 96-bit random IV and 128-bit tag. Existing encrypted vaults and transfers retain their format. Unlock the vault with its password, then select **Set up biometric unlock**. Android Keystore releases a vault key for that account and project after a strong biometric check on the same device. The password remains available for unlocking and is required to edit or import secrets. Vault fields are ephemeral. Clipboard clearing retries when Android next gives Bulletin clipboard access. The demo vault contains sample values only.

## Firebase Authentication

The Android client uses Firebase project `context-haveitall`. Email signup asks for a username, email, and password, then verifies the email address. Authenticator enrollment is optional for the workspace and required before vault access. Approve each new installation with a Firebase authenticator code, and verify another code before sharing a secret. Firebase also challenges subsequent sign-ins for accounts that enroll an authenticator. Email verification and password recovery use Firebase links. With Google, choose a permanent username after first sign-in.

Vaults use Dev and Prod. Older Staging entries remain visible in Dev. Once unlocked, adding secrets and importing UTF-8 `.env` files use the in-memory vault key. Reveal, copy, and deletion require the vault password. Selecting a file locks the vault while Android's picker is open. Unlock it again to complete the import or biometric-confirmed export. A `.env` export contains plaintext. **Receive encrypted secret** accepts a single secret exported by **Share encrypted**, using its separate transfer password.

Verification emails generated by this build use Firebase Hosting App Links and open Bulletin to apply the verification code. The app refreshes the matching account and continues username setup. Install the updated APK and request a fresh verification email to use this flow. Password-reset actions continue through their existing web handler.

Fetch the registered Android configuration when setting up a new checkout:

```powershell
firebase apps:sdkconfig ANDROID "1:1058417884841:android:9914bc54c71bc6218b33b8" --project context-haveitall
```

Save the configuration as `app/google-services.json`. Register the SHA-1 and SHA-256 of any signing key used to distribute this app, and refresh the configuration after changing OAuth settings. Authenticator enrollment requires Identity Platform and a TOTP provider in the Firebase project.

## Account sync

The same Firebase account restores saved projects, notes and comments, issues and sprints, bug images, message drafts, the display name, and encrypted vaults on another device. Room remains available offline and sync resumes when the app runs with a connection. Check **Cloud sync** in Account & settings before uninstalling or switching devices. Unlock a restored vault with its existing password and set up biometrics on the new device.

Firestore rules isolate each workspace to its Firebase user ID. Sign-in credentials, vault passwords, and device Keystore keys are outside the sync payload. Independent changes merge automatically. For competing changes to the same field, the uploading edit is used and a private copy of the preceding remote revision is retained. Concurrent vault edits are compared as encrypted envelopes. A shared edit history or conflict-restoration interface is outside this account sync implementation.

Deploy the sync rules and index exemptions with the Firebase CLI:

```powershell
firebase deploy --only firestore:rules,firestore:indexes --project context-haveitall
```

## Project chat

Open **Chats → Start chat** (or long-press an owned project to invite a teammate) to enable a project's shared chat. The owner can create a single-use invitation for a teammate's verified sign-in email and copy the code or link. The teammate opens **Chats → Join chat** or **Projects → Project list actions → Join chat** and pastes the invite code or link. Joined projects appear under **Project Chats** in **Chats** and under **Shared projects** in **Projects**. Inside a chat thread, **Chat actions** gives access to **Members**, **Invite teammate** (for owners), **Shared work**, **Saved drafts** (for local projects), and **Leave chat** (for invited members).

Invitation creation opens a draft in the device's mail app. The sender completes sending there. It includes a Join Bulletin link and HTML button for compatible mail clients. The temporary Firebase Hosting page opens the installed Android app or explains Android signup while the website is coming soon. Android retains a clicked invitation through signup and redeems it after the invited address is verified. Automated email delivery requires a configured mail provider and verified sender.

Current membership gates group access. Only the two members of a DM can read it. The project owner can remove members from **Chat actions → Members**. Existing private drafts remain available under **Chat actions → Saved drafts**, where they can be copied into a conversation. The live view reads 40 messages at a time and loads earlier pages on demand.

Use the **Assignee** dropdown on shared issues or in **Edit details** on a private issue. The dropdown lists current project members and includes **Unassigned**. Shared assignments sync with the board, and Firebase checks that a new assignee is a current member.

Set **Story points** when creating a task or from its details. Sprint **Reports** show completed, remaining, and total story points for the assigned work, with a burndown of remaining points over time. Work marked Done contributes to completed points. All other workflow states contribute to remaining points. Unestimated issues contribute zero and are flagged until estimated. Shared reports use server time and UTC dates so teammates see the same trend.

Touch and hold a note or folder to share a Markdown file or a ZIP of the folder's notes, or to delete it after confirmation. Touch and hold an owned project to invite a teammate or open exact-name deletion. Invited members can ask the owner to delete a shared project from its card.

The account that owns and invites members to a project is the only one that can delete it or remove its shared issues and sprints. Members can send the owner a DM using **Ask owner to delete**. Deleting a sprint returns its issues to the backlog. Owners confirm project deletion by typing its exact name. Bulletin records the closure in Firebase, revokes member access and pending invites, and removes the owner's private workspace copy. The closure record prevents reopening a previously deleted project, while old backend documents and backups follow existing retention.

## Web integration contract

Firebase handles sign-in, private workspace sync, and member-only chat and shared work between Android accounts. Existing private tasks and sprints belong to the owner's Work tab. Shared work added through Chat is available to invited members. Sharing notes or vaults and connecting the web companion require a deployed Bulletin backend URL, authorization contract, and web vault fixtures. The Web Crypto fixture in the tests exercises the Android envelope and primitives. Actual web vault interoperability requires a fixture from the web app that specifies salt encoding, password encoding, payload format, IV and tag encoding, associated data, and the encrypted verification token.

| Area | Contract to confirm with the web backend |
| --- | --- |
| Sessions and projects | HTTPS base URL, sign-in and token refresh mechanism, membership and role enforcement, invite redemption and link format. |
| Notes and board | Stable project, note, folder, thread, sprint and task IDs, versioned mutations and idempotency keys, upload limits, status values, UTF-16 offset semantics, and a cursor for incremental changes. |
| Realtime chat | Membership-scoped channel and DM subscriptions, ordered message IDs and replay cursors, presence, typing and attachment policies. |
| Vault | Project salt, versioned authenticated payload, verification token and key-rotation rules. Server endpoints receive ciphertext only. |
| Notifications | Device token registration and revocation, authenticated sender, and a channel or DM identifier that can be resolved after sign-in. |

### Firebase Cloud Messaging setup when a backend is available

Register `com.tldr.workspace` as an Android app in the intended Firebase project. Add the project’s Android client configuration, enable the Google Services plugin, add Firebase Messaging through the Firebase BOM, and implement token refresh registration and notification routing. Request notification permission on supported Android versions. Keep FCM sending credentials in trusted backend infrastructure. [Firebase Android setup](https://firebase.google.com/docs/android/setup) · [FCM Android client](https://firebase.google.com/docs/cloud-messaging/android/client)

For a cost-controlled pilot, use Firestore’s free quota and measure chat fan-out and reconnect reads before increasing traffic. Parse imports locally, limit listeners to the conversation being viewed, and paginate older messages by cursor. [Firestore billing](https://firebase.google.com/docs/firestore/pricing)

## Source conventions

Keep source files at or below 750 lines of code, excluding comments. Add KDoc to functions with named `@param` tags and `@return` where the function returns a value. Keep screen rendering separate from persistence and business logic.
