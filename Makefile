JAVA_HOME ?= /Applications/Android Studio.app/Contents/jbr/Contents/Home
EMULATORS = PATH="$(JAVA_HOME)/bin:$$PATH" firebase emulators:exec --project demo-famiro --only

.PHONY: test test-emulator deploy-rules

test:
	./gradlew :core:test

test-emulator:
	cd firestore && bun install --frozen-lockfile
	$(EMULATORS) firestore "cd firestore && bun run test"

deploy-rules:
	firebase deploy --only firestore:famiro --project $(ENV)
