# Hacktype

A JavaFX typing game with accounts, saved results, and a leaderboard. The desktop interface uses the existing Java scoring logic and SQLite database directly.

## Requirements

- JDK 25 or newer
- OpenJFX SDK (`yay -S java-openjfx-bin` on Arch Linux)
- `sqlite3` command-line program

## Run locally

```bash
./run.sh
```

The JavaFX window opens automatically. Set `PATH_TO_FX` to the OpenJFX SDK's `lib` directory if it is installed in a custom location. Data is saved in `data/hacktype.sqlite`.
Appearance settings are saved locally in `data/settings.properties`.

The previous browser interface is available with `./run-web.sh` at <http://localhost:8080>.

Run the in-process smoke test and JavaFX compile check with `./test.sh`.

## Current features

- 15-, 30-, and 60-second tests with live WPM and accuracy
- Direct typing on a three-line prompt with an animated caret
- Results screen with a WPM-over-time graph
- Searchable public profiles with 15s/30s/60s averages, progress graphs, test histories, and editable About text
- Light and Dark themes with adjustable typing text size
- Punctuation and number practice options
- A bundled pool of 613 words with no adjacent repeated words
- Guest practice
- Registration and login with PBKDF2 password hashes
- Saved results for signed-in users
- Personal bests by test duration
- Leaderboards by test duration
- Personal coach with key and word error maps and targeted 30-second drills
- Daily 30-second challenge with a shared prompt, streak achievements, a daily leaderboard, and monthly rankings

The server calculates saved scores from a challenge it issued. This is an initial safeguard, not a complete anti-cheat system.
Punctuation and number practice results are saved to history, while the standard leaderboards show standard tests only. Profile averages and progress graphs include every saved test in the selected time mode. Profiles and test histories are public; only the account owner can edit their About text.
Coach error maps use tests saved after version 2.3. Daily challenges require an account, allow one result per local calendar day, and use the same prompt for all accounts on that day. Daily and drill results appear in the 30-second profile history and are excluded from the standard leaderboard.
