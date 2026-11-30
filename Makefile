JAVA_HOME ?= /Applications/Android Studio.app/Contents/jbr/Contents/Home
EMULATORS = PATH="$(JAVA_HOME)/bin:$$PATH" firebase emulators:exec --project demo-famiro --only

REGION = asia-northeast1
IMAGE = $(REGION)-docker.pkg.dev/sugu-shared/apps/famiro-api
SHA ?= $(shell git rev-parse --short=12 HEAD)
PROJECT_staging = sugu-staging
PROJECT_prod = sugu-famiro-prod
DATABASE_staging = famiro
DATABASE_prod = (default)
SITE_staging = https://sugu-famiro-staging.web.app
SITE_prod = https://famiro.zuno8.com
PRICE_staging = price_1Uf0igBEGapcxrkbq8tsrdMZ
PRICE_prod =
FREE_UNTIL = 2027-06-30
PROJECT = $(PROJECT_$(ENV))

.PHONY: test test-emulator deploy-rules image deploy-api deploy-web

test:
	./gradlew :core:test
	cd api && go vet ./... && go test ./...

test-emulator:
	cd firestore && bun install --frozen-lockfile
	$(EMULATORS) firestore "cd firestore && bun run test"
	$(EMULATORS) firestore "cd api && go test -count=1 ./internal/repository/"

deploy-rules:
	firebase deploy --only firestore:main --project $(ENV)

image:
	docker buildx build --platform linux/amd64 -t $(IMAGE):$(SHA) --push api

deploy-api:
	gcloud run deploy famiro-api --project $(PROJECT) --region $(REGION) --image $(IMAGE):$(SHA) \
		--service-account famiro-sa@$(PROJECT).iam.gserviceaccount.com \
		--execution-environment gen1 --cpu-boost --memory 128Mi --min-instances 0 --max-instances 2 \
		--allow-unauthenticated --labels product=famiro \
		--set-env-vars "GCP_PROJECT_ID=$(PROJECT),FIRESTORE_DATABASE_ID=$(DATABASE_$(ENV)),PUBLIC_URL=$(SITE_$(ENV))/api,STRIPE_PRICE_ID=$(PRICE_$(ENV)),FREE_UNTIL=$(FREE_UNTIL)" \
		--set-secrets "STRIPE_SECRET_KEY=famiro-stripe-secret-key:latest,LICENSE_SIGNING_KEY=famiro-license-signing-key:latest,TURNSTILE_SECRET_KEY=famiro-turnstile-secret-key:latest"
	gcloud artifacts docker tags add $(IMAGE):$(SHA) $(IMAGE):$(ENV)

deploy-web:
	cd web && bun install --frozen-lockfile && MODE=$(ENV) bun run build
	firebase deploy --only hosting:web --project $(ENV)
