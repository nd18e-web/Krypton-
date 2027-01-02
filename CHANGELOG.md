## 1.0.0V

Version 1.0.0V

We've started the version numbers over and removed the older releases to keep things tidy. If you have an older Krypton, install this one by hand once.

### Security
- Updates without a valid SHA-256 checksum are now rejected.
- Pop-up dialogs from pages show which domain they come from.
- Phishing protection is on by default (if you turned it off, it stays off). It also covers pages opened right after launch.

### Fixes
- The address bar is correct after going back from a phishing warning.
- A tab that keeps crashing is no longer reloaded over and over.
- Fixed memory leaks with downloads and closed tabs.
- The phishing list uses less memory.

### Under the hood
- Tidied up the code: split `MainActivity`, moved to coroutines, shared one network client, removed comments.
- Releases are now built from tags like `1.0.0V`, and signing is a separate step.
- Renovate handles dependency updates.
- Added more tests.
