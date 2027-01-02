# KoaMark — account deletion / release checks

Developer: RSCH. Public support email: koamark.app@gmail.com.

Before publishing the account deletion page, confirm the support mailbox works, the verified-request response target of 30 days is achievable, and the intended audience is not children under 13.

## External requests

1. Accept deletion requests at the support email, without requiring an installed app. Verify ownership using an email challenge to the address already associated with the account (do not request a password or authentication codes). Do not disclose whether another person's account exists.
2. In the existing Firebase project, find the verified account's UID in Authentication. Disable that account to stop token refreshes. Existing Firebase ID tokens can last up to one hour; do not assume disabling the account immediately prevents all authenticated writes.
3. Once existing tokens have expired, delete only that UID's Firestore records recursively under `users/{uid}`. Current data is in the `parkings`, `permits`, and `settings/vehicles` subcollections; the parent document can be absent. Confirm there are no remaining subcollections or documents, then delete the Authentication user. Never delete the full users collection. Recheck the UID for residual data.
4. Verify completion and reply to the requester. Explain that photos/local copies on other devices and user-controlled Android backups cannot be erased remotely by the developer.
5. For pre-release AI test accounts, also review any identifiable quota ledger or tester authorization data associated with that UID, and remove it where applicable. The release AI guard remains disabled. Do not expose account credentials or private identifiers in public issues.

## Before production

- Test in-app deletion using a disposable verified test account with cloud parking, permit and vehicle records and local photos. Verify Firestore, Authentication, local state, sign-in failure and a second device; check offline/failed-deletion behavior.
- Decide whether local photos should be excluded from Android backup, and align the privacy text with the final implementation.
- Keep Firestore rules restricted to each verified account; verify deployed rules, not only the checked-in file.
- The new application ID `com.rangosch.koamark` is registered in the existing Firebase project and the Android config and Gradle are updated. Verify debug signing fingerprints and add the Google Play app-signing fingerprints when available; build and test the new app.
- Verify Google Maps restrictions, release App Check / Play Integrity, and any debug backend app ID binding.
- Publish the two HTML pages over HTTPS, verify they are reachable without authentication, and add the privacy policy link inside the app and both URLs in Play Console.

References:
- https://firebase.google.com/docs/auth/admin/manage-sessions
- https://firebase.google.com/docs/firestore/manage-data/delete-data
- https://support.google.com/googleplay/android-developer/answer/13327111
