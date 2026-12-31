# Put the online game service on the Internet

This page takes you, the product owner, from an active domain to a first match on two phones. You need no knowledge of Cloudflare. Only you deploy: agents don't, unless you ask for it by name.

- **Do steps 1 to 6 once**, in order. After that, a deploy is step 4 alone.
- **Use Safari for every Cloudflare page.** Its “are you human” check has failed to load in another browser on this Mac.
- **Use the Terminal app for every command**, not a Claude Code session. Outside Terminal, Wrangler can't ask you a question, and picks an answer itself. Wrangler is Cloudflare's command-line tool. It is already in this repository, so there is nothing to install. It may suggest a newer tool called `cf`: ignore that.
- **`play.example.com` stands for your own address**, everywhere on this page.
- **Keep the address, the client ID and the password out of the repository, issues and chats.** Commands print some of them, so don't paste their output there either.
- **It costs nothing.** The free plan stops when it runs out, and never sends a bill. If a page asks for a payment card or suggests a paid plan, close it.

## 1. Check that the domain is active

1. In Safari, open [dash.cloudflare.com](https://dash.cloudflare.com) and sign in.
2. Find `alasdair.md` in the list of domains. It should say **Active**.
3. Click it, then open [its DNS records](https://dash.cloudflare.com/?to=/:account/:zone/dns/records). Five records belong to your website on GitHub Pages. Each should have a grey cloud and say **DNS only**. Leave them like that: the website needs it.
4. Open [its security settings](https://dash.cloudflare.com/?to=/:account/:zone/security/settings) and choose the **Bot traffic** filter. **Bot fight mode** should be off.

Cloudflare suggests security features like that one, and offers to turn them on with one click. Leave them all off, above all Bot fight mode and Under Attack mode. They test whether a visitor is a web browser. The apps aren't browsers, so they can be blocked. Cloudflare says itself that Bot fight mode [may challenge mobile app traffic](https://developers.cloudflare.com/bots/get-started/bot-fight-mode/#considerations), and on the free plan it can't make an exception for ours.

## 2. Sign in to Cloudflare from Terminal

1. In Terminal, go to the folder that holds the branch you want to deploy. This lists the folders and their branches:

   ```sh
   git -C ~/dev/personal/cute worktree list
   ```

2. Type `cd`, a space, the folder's path and `/server`, and press Return. Stay in this folder for steps 2 to 5.
3. Install what the service needs. It ends by saying how many packages it added:

   ```sh
   npm ci
   ```

4. Sign in:

   ```sh
   npx wrangler login
   ```

   Your default browser opens a Cloudflare page that asks whether Wrangler may use your account. Click **Authorize** (it may say **Allow**). Terminal then says `Successfully logged in.`

**If the page stays blank, or the human check doesn't load,** leave Terminal as it is. Copy the long address that it printed after `Opening a link in your default browser:`, and paste it into Safari. You have two minutes. If Terminal says `Timed out waiting for authorization code`, run this instead, which opens no browser, and paste the address it prints into Safari:

```sh
npx wrangler login --browser=false
```

## 3. Choose the address

1. Pick a short name to go in front of `.alasdair.md`, such as `play` in `play.example.com`.
2. Look for that name in the DNS records from step 1. **It must not be there.** Cloudflare makes the record itself, and the certificate that phones check. Never use `alasdair.md` alone or `www`: those are your website.
3. Don't open the new address yet. It doesn't exist, and your Mac would remember that for a few minutes.
4. Show the Google web client ID that the apps already use:

   ```sh
   grep cuteGoogleWebClientId ~/.gradle/gradle.properties
   ```

   It is the part after `=`, and ends in `.apps.googleusercontent.com`.
5. Open the private file that the deploy reads. It is outside the repository:

   ```sh
   mkdir -p ~/cute-playtest
   nano ~/cute-playtest/deploy.env
   ```

6. Type these two lines, with your own address and client ID. Use no spaces, and no `https://`:

   ```sh
   SERVICE_HOST=play.example.com
   GOOGLE_CLIENT_ID=000000000000-example.apps.googleusercontent.com
   ```

7. Press Control-O and then Return to save, and Control-X to close. Check it with `cat ~/cute-playtest/deploy.env`, which shows the two lines.

## 4. Deploy

In the `server` folder of the branch to deploy:

```sh
npm run deploy
```

It takes a minute or two, and stops at the first thing that is wrong:

1. It checks that both private values are there, and that everything in `server/` is committed.
2. It installs the packages, and runs the tests and the typecheck, which looks for mistakes in the code without running it.
3. It uploads the service, labelled with the branch and commit. Wrangler prints your address with `(custom domain)` beside it.
4. It asks the public address for a game, as a Player who doesn't exist. Only the service itself gives the right refusal.

**It worked if it ends with `Done. This release is live, and answers at its public address.`** If it ends with `Stopped:`, the words after that say why, and [If something goes wrong](#if-something-goes-wrong) says what to do. A notice after that about a new version of npm doesn't matter.

What you may meet the first time:

- **Wrangler asks you to choose a `workers.dev` name.** We don't expect it: that is a second, free address, and ours is turned off. Cloudflare's documentation doesn't say whether a new account must have one. If it asks, any name will do.
- **A new line in the DNS records.** Cloudflare has added your address, with an orange cloud, **Proxied**. Leave it like that. It is the opposite of the five grey ones, and both are right.

## 5. Set the dashboard's password

The dashboard shows you who is playing. Until it has a password it doesn't exist, and `/admin` says `404`. Do this after the first deploy, because a password can only be added to a service that is there.

1. Make a long random password. This puts it on the clipboard and shows nothing:

   ```sh
   openssl rand -hex 20 | pbcopy
   ```

2. Open the Passwords app, add an entry for your address with the user name `operator`, paste the password, and save.
3. Give it to the service. At `Enter a secret value:`, paste it and press Return:

   ```sh
   npx wrangler secret put ADMIN_PASSWORD
   ```

   It says `Success! Uploaded secret ADMIN_PASSWORD`. If it asks to create a new Worker instead, answer `n`: the first deploy hasn't happened yet.
4. In Safari, open `https://play.example.com/admin`. Enter `operator` and the password. You see **Open matches** and **Players**, both empty.

Later deploys keep the password. To change it, do this step again.

## 6. Point both apps at it

Neither app needs a certificate installed.

Go up to the top folder of the branch first, with `cd ..`.

### iPhone

The address goes in when the app is built. [The iOS notes](../ios/ONLINE-CHECKPOINT.md) explain the other settings.

1. Copy your private iPhone settings into this folder. Git ignores the copy:

   ```sh
   cp "$HOME/Library/Application Support/Cute/iPhone Playtest/Local.xcconfig" ios/Config/Local.xcconfig
   ```

2. Open the copy:

   ```sh
   nano ios/Config/Local.xcconfig
   ```

3. Move down with the arrow keys to the line that starts with `ONLINE_SERVER_ADDRESS`, and change it to your address. Keep the odd `/$()/`, because two slashes together would start a comment. Save and close as in step 3:

   ```
   ONLINE_SERVER_ADDRESS = https:/$()/play.example.com
   ```

4. Open the project in Xcode:

   ```sh
   open ios/Cute.xcodeproj
   ```

5. Connect the iPhone with a cable and unlock it. At the top of the Xcode window choose **Cute**, then your iPhone, and press the ▶ button. The app opens on the phone. If the phone refuses, Xcode says what to turn on, such as Developer Mode.

### Android phone

The app reads the address from a small file on the phone, so you can change it without a new build. Only a debug build does this, which is what these commands make. [The Android notes](../docs/android-online-checkpoint.md) say more.

1. Connect the phone with a cable, unlock it, and turn on **USB debugging** in its Developer options. Accept the question it asks about this Mac.
2. Build the app. It ends with `BUILD SUCCESSFUL`:

   ```sh
   export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
   export ANDROID_HOME="$HOME/Library/Android/sdk"
   (cd android && ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug)
   ```

3. Install it. It ends with `Success`:

   ```sh
   adb="$ANDROID_HOME/platform-tools/adb"
   "$adb" -d install -r android/app/build/outputs/apk/debug/app-debug.apk
   ```

4. Give it the address from your private file, and close the app if it is open. This prints nothing:

   ```sh
   . ~/cute-playtest/deploy.env
   printf '{"baseUrl":"https://%s"}\n' "$SERVICE_HOST" |
     "$adb" -d shell "run-as md.alasdair.cute sh -c 'umask 077; mkdir -p files; cat > files/online-endpoint.json'"
   "$adb" -d shell am force-stop md.alasdair.cute
   ```

### The first match

1. Put the two phones on different networks: turn Wi-Fi off on one of them.
2. On each phone open **Online play** and sign in with Google. **Use a different Google account on each**, because one account is one Player.
3. Choose a name on each, pick the same points target, and press **Play** on both. They are paired within a few seconds.
4. Play a whole game, and look at the dashboard while you do.

## 7. After the first match, look at two things

**Does the free plan give the service enough time?** It may allow each request only about 10 milliseconds of work, and only a real match shows whether that is enough.

1. Open [Workers & Pages](https://dash.cloudflare.com/?to=/:account/workers-and-pages), click **cute-online-game**, then **Metrics**.
2. Find **CPU time** and note its numbers. About 10 ms is the limit. P50 is an ordinary request, and P99 is close to the slowest.
3. Find **Errors by outcome**. Look for `Exceeded CPU limit`.
4. Open [Durable Objects](https://dash.cloudflare.com/?to=/:account/workers/durable-objects). A Durable Object is Cloudflare's name for the one place where the service runs and keeps its data. Click the one whose name has **OnlineGame** in it, then **Metrics**. Look for errors here too.

If you see `Exceeded CPU limit`, stop there. **Don't upgrade the plan.** Say so on [#233](https://github.com/ajmccall/cute/issues/233), and you decide what to do before anything costs money.

**Can you see the stored data?** You need this to remove a stuck match, and Cloudflare doesn't say whether the free plan has it. Do steps 1 to 3 of [Remove a stuck match](#remove-a-stuck-match), and change nothing. If you can't get that far, say so on [#233](https://github.com/ajmccall/cute/issues/233).

## 8. Afterwards

**Deploy another branch, or a newer commit.** Do step 4 in that branch's folder. There is one service, so it replaces what everyone is playing on. Matches carry on, unless the stored data has a new version. If you change to a branch that doesn't contain the live one, first ask whoever built it whether the two store data differently under the same number. [Stored data](README.md#stored-data) says what goes wrong.

**See what is live.** Open [Workers & Pages](https://dash.cloudflare.com/?to=/:account/workers-and-pages), **cute-online-game**, **Deployments**. Each deploy says its branch and commit, such as `my-branch at 1a2b3c4`. Setting the password adds an entry of its own, so look at the one below it.

**Go back to a commit that worked.** Find its short code in that list. Check it out in a folder of its own, beside the others, and deploy it. From any folder of the repository, with the code in place of `1a2b3c4`:

```sh
cd "$(git rev-parse --show-toplevel)"
git worktree add ../cute-earlier 1a2b3c4
cd ../cute-earlier/server
npm run deploy
```

When you no longer need the folder, `git worktree remove ../cute-earlier` deletes it from inside any other folder of the repository.

**A new stored-data version starts empty.** Some builds keep their data in a new way, and [Stored data](README.md#stored-data) then has a higher number. After such a deploy there are no matches or names, and everyone signs in again. The old data isn't deleted: deploy the older build and its matches are back.

**The free plan's daily stop.** Cloudflare allows 100,000 requests a day, which is about 27 hours of play, all matches added together. When they run out, the service stops until midnight UTC, which is 1 am in a British summer. Players see “Can’t reach the game” over the last board, or “Couldn’t reach the online game service.”, each with **Retry**. Nobody is signed out and no match is lost, but a running Clock keeps running, so a game in play is probably lost on time. It starts again by itself.

### Remove a stuck match

This is for a match that its Players can't finish or leave. It clears the board for good: you can't undo it.

You do it in Data Studio, Cloudflare's page for looking at stored data and changing it. **We haven't been able to open Data Studio ourselves.** The names below come from [Cloudflare's own page about it](https://developers.cloudflare.com/durable-objects/observability/data-studio/), and in step 6 from the similar editor that runs on this Mac. If something looks different and you aren't sure, stop and ask on [#233](https://github.com/ajmccall/cute/issues/233).

1. In Safari, open [Durable Objects](https://dash.cloudflare.com/?to=/:account/workers/durable-objects), click the one whose name has **OnlineGame** in it, then **Data Studio**.
2. It asks which object to open. Type `storage-v` and the number in [Stored data](README.md#stored-data), with no space. Read that page in the folder you last deployed from.
3. A list of tables appears, with `matches` and `matchmaking` in it. Click `matches`. It has a row for each match. If it's empty, the number in step 2 was probably wrong.
4. Click the **Query** tab. Copy the two statements in [Remove a match](README.md#remove-a-match), and paste them there.
5. In another Safari tab, open your dashboard, `https://play.example.com/admin`. Under **Open matches**, find the row with the two Players' names. In its last column, **IDs · click to copy**, click the button that starts with **Match**, not **Game**. The page says `Match ID copied.` Back in Data Studio, paste the ID in place of `MATCH_ID` in both statements. Keep the quote marks around it.
6. Run both statements. **Run** may do only the one that the cursor is in. If so, open the menu beside it and choose **Run all statements**. Doing it twice does no harm.
7. On the dashboard, click **Refresh**. The match is gone from **Open matches**. Each Player's phone says “This match is no longer available.”, and they can join a new one. If the match is still there, check the ID in both statements and run them again.

## If something goes wrong

If the tests, the typecheck or the upload fails, the last release stays live, so there is no hurry. The one exception is an upload that failed over **custom domains**: the new service is there, but its address may not be. Put that right and deploy again.

| What you see | What to do |
| --- | --- |
| `You already have DNS records that conflict` | Answer `n`. The name is taken, perhaps by your website. Choose another in `deploy.env` (step 3). |
| `Paths are not allowed in Custom Domains` | `SERVICE_HOST` has `https://` or a slash in it. Leave only the name. |
| Another message about the domain, which Cloudflare also calls the zone | Check that the domain is **Active** (step 1), and that `npx wrangler whoami` shows the account that has it. |
| `Would you like to continue?`, because settings were changed in the dashboard | Answer `y`. The repository's settings are the right ones. |
| `the service did not answer`, with `Could not resolve host`, `certificate`, `SSL` or `000` | The address is too new. Wait ten minutes, then open `https://play.example.com/v1/me/game` in Safari. `{"error":"invalidCredential"}` means that it works, and you needn't deploy again. If it still fails after an hour, ask for help. |
| `the service did not answer`, with `403` or `Just a moment` | A security feature is in the way. Turn it off (step 1), then deploy again. |
| `the service did not answer`, with anything else | The new release is probably broken. Go back to a commit that worked (step 8). If it's the first deploy, ask for help. |
| A phone that you signed in before says “Couldn’t reach the online game service.” | It is still using the address of the old service on the Mac. On Android, choose **Sign out**, then sign in again. An iPhone offers only **Retry** there: say so on [#233](https://github.com/ajmccall/cute/issues/233). |
| The deploy says `Done`, but an app can't reach the service | Check the address in step 6. If it's right, open the [security settings](https://dash.cloudflare.com/?to=/:account/:zone/security/settings), turn off **Browser integrity check**, and try again. It is on from the start, and [can stop an app](https://developers.cloudflare.com/waf/tools/browser-integrity-check/) that it doesn't recognise. |
