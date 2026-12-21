# Tena field assistant

An offline-first Android app for recording home visits to children under five, built as a study of the problems a
community health worker's phone has: no signal for hours, a shared list of families, and guidance in a paper booklet.

**This is a demo. It is not clinical advice, no clinician has checked it, and it must not be used to care for a real
child.** The guidance is a short paraphrase of public documents, and all names in the tests are made up.

## What it does

- Keeps a list of children and their visits on the phone. Everything except written AI answers works with no connection.
- Gives each visit a level (home care, follow up, treat today, refer urgently) while the form is being filled in.
- Says "something is missing" when a needed measurement was not taken, and will not save a visit until the worker says
  the danger signs were checked.
- Sends changes when a connection appears, and asks the worker to choose when two people edited the same child.
- Searches the guidance in English or Amharic on the phone. With a connection, the server can answer in a few
  sentences and show the passages behind them.

## How it is put together

| Folder | What it holds |
|---|---|
| `core/` | Plain Kotlin with no Android in it: the triage rules, the guidance search and the sync engine |
| `app/` | The Android app: Compose, Room, WorkManager, OkHttp |
| `server/` | FastAPI and SQLite: receives changes, sends other people's, answers questions |
| `shared/` | The guidance, and the test cases that both languages run |

### Decisions worth knowing

**Fixed rules decide the level, never a language model.** The rules live in `core/.../Triage.kt` and again in
`server/tena/triage.py`. Both run the same cases from `shared/triage-cases.json`, so a change to one side alone fails
its tests.

**A change and its place in the send queue are saved in one transaction.** If the phone dies halfway, either both exist
or neither does.

**Sending twice is safe.** Each change keeps one id for life. If the reply is lost, the phone sends the change again and
the server returns its first answer.

**Conflicts are shown, not merged.** A change carries the version it started from. If the server has moved on, the phone
keeps both copies until the worker picks one. Visits are written once and never edited, so they cannot conflict.

**The AI may only rewrite passages that search found.** If the answer cites nothing, is cut off, or the service is down,
the app removes it and shows the passages themselves. If search finds nothing, the model is not called at all.

## Run it

Server, with Python 3.13:

```sh
cd server
pip install -r requirements-dev.txt
python -m pytest -q

# Choose an access code. Only its hash is given to the server.
CODE="pick-a-long-code"
export TENA_WORKERS="{\"$(printf %s "$CODE" | sha256sum | cut -d' ' -f1)\": {\"worker_id\": \"w1\", \"post_id\": \"kela\"}}"
uvicorn tena.app:from_env --factory --port 8000
```

Written answers are off by default. To turn them on, set `TENA_AI=on` and sign in:

```sh
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

App, with JDK 21 and the Android SDK:

```sh
./gradlew :core:test :app:testDebugUnitTest   # also saves a picture of each screen in app/build/screens
./gradlew :app:installDebug
```

In the app, open Sync and enter the server address and the access code. From the emulator, a server on your own machine is
`http://10.0.2.2:8000`. Only debug builds may use plain HTTP.

`./gradlew :core:test -PcoreOnly` runs the rules, search and sync tests without the Android SDK.

## Known limits

- The app covers ages 2 to 59 months, and only the signs in `Assessment`.
- The Amharic text has not been reviewed by a health professional.
- Search matches words, not meaning. In Amharic, "football" and "foot" share a stem, so a football question can bring up
  the passage on swollen feet.
- The access code and the records sit in the app's private storage without extra encryption. Real patient data would need
  an encrypted database, a screen lock and a way to wipe a lost phone.
- SQLite and one server process are enough for a demo, not for a district.
- The written answers are tested against a stand-in for the AI service, not measured for quality.

## Sources

The guidance paraphrases the
[IMNCI Chart Booklet, Zimbabwe adaptation, 2016](https://platform.who.int/docs/default-source/mca-documents/policy-documents/operational-guidance/ZWE-CH-14-01-OPERATIONALGUIDANCE-2016-eng-IMNCI-Chart-Booklet.pdf)
and the [Ethiopian Health Extension Programme module on childhood illness](https://www.open.edu/openlearncreate/mod/oucontent/view.php?id=245&section=1.7).
Ethiopia's current national chart booklet may differ.
