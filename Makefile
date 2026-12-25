BREW         := $(shell brew --prefix 2>/dev/null)
export JAVA_HOME    ?= $(BREW)/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME ?= $(BREW)/share/android-commandlinetools
# Without --no-metrics the CLI reports each command it runs to Google.
ANDROID      := $(BREW)/bin/android --no-metrics --sdk=$(ANDROID_HOME)
BUILD_TOOLS  := 37.0.0
NDK_VERSION  := 30.0.16248370
export ANDROID_NDK_HOME := $(ANDROID_HOME)/ndk/$(NDK_VERSION)
SDK_PACKAGES := platforms/android-37.2 build-tools/$(BUILD_TOOLS) ndk/$(NDK_VERSION)
ADB          := $(ANDROID_HOME)/platform-tools/adb
DEBUG_KEY    := $(HOME)/.android/debug.keystore
GRADLE       := ./gradlew --quiet
JNI_LIBS     := build/jniLibs
# scripts/server.sh writes every ABI's; this one stands for them all.
SERVER_LIBS  := $(JNI_LIBS)/arm64-v8a/librabbitears.so

# No Gradle daemon in CI, here or in the scripts: each job's machine goes with
# the job.
ifdef CI
export GRADLE_OPTS := -Dorg.gradle.daemon=false $(GRADLE_OPTS)
endif

.DEFAULT_GOAL := help
.PHONY: help deps server build run smoke test test-unit style format checks android-lint lint release deploy clean

help: ## Print this target list
	@grep -hE '^[a-z0-9-]+:.*##' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-16s %s\n", $$1, $$2}'

# Without Homebrew, JAVA_HOME and ANDROID_HOME name a JDK and an SDK that are
# already there, with sdkmanager, and Go and Node are on PATH.
deps: ## Install a JDK, the Android SDK and NDK, Go, Node and shellcheck
ifneq ($(BREW),)
	brew list --formula openjdk@21 >/dev/null 2>&1 || brew install openjdk@21
	brew list --cask android-commandlinetools >/dev/null 2>&1 || brew install --cask android-commandlinetools
	$(ANDROID) sdk install $(SDK_PACKAGES)
	command -v go >/dev/null || brew install go
	command -v node >/dev/null || brew install node
	command -v shellcheck >/dev/null || brew install shellcheck
else
	[ -d "$(ANDROID_NDK_HOME)" ] || yes | "$(ANDROID_HOME)/cmdline-tools/latest/bin/sdkmanager" "ndk;$(NDK_VERSION)" >/dev/null
	command -v shellcheck >/dev/null || sudo apt-get install -y shellcheck
endif

$(SERVER_LIBS): server-version scripts/server.sh
	scripts/server.sh $(JNI_LIBS)

server: $(SERVER_LIBS) ## Cross-compile the server at server-version for each ABI into build/jniLibs

build: $(SERVER_LIBS) ## Unsigned debug APK in app/build/outputs/apk/debug, the server packed in
	$(GRADLE) :app:assembleDebug

# A device refuses the unsigned APK, so a copy is signed with the debug key
# Android Studio would use.
build/app-debug.apk: build $(DEBUG_KEY)
	$(ANDROID_HOME)/build-tools/$(BUILD_TOOLS)/apksigner sign --ks $(DEBUG_KEY) --ks-pass pass:android \
		--out $@ app/build/outputs/apk/debug/app-debug-unsigned.apk

$(DEBUG_KEY):
	mkdir -p $(@D)
	$(JAVA_HOME)/bin/keytool -genkeypair -keystore $@ -storepass android -keypass android \
		-alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Android Debug,O=Android,C=US"

run: build/app-debug.apk ## Install the debug build on the running emulator or attached device, and open it
	$(ANDROID) run --apks=build/app-debug.apk

smoke: build/app-debug.apk ## On the one running emulator or device: start the server from adb and after a reboot, each time until its health answers
	ADB="$(ADB)" scripts/smoke.sh build/app-debug.apk

test: style lint test-unit build ## Every gate CI enforces but smoke

test-unit: ## JVM unit tests, no emulator; the release notes script
	$(GRADLE) :app:testDebugUnitTest --rerun
	scripts/release-notes-test.sh

style: ## ktfmt in checking mode
	$(GRADLE) :app:ktfmtCheck

format: ## ktfmt in place
	$(GRADLE) :app:ktfmtFormat

checks: style ## ktfmt and shellcheck: every linter but Android lint
	shellcheck -x gradlew scripts/*.sh

android-lint: ## Android lint
	$(GRADLE) :app:lintDebug

lint: checks android-lint ## Every linter

release: $(SERVER_LIBS) ## CI only, on a v* tag: build the release APK signed with the upload key into build/ (make release TAG=v0.1.5)
	ANDROID_BUILD_TOOLS="$(ANDROID_HOME)/build-tools/$(BUILD_TOOLS)" scripts/release.sh "$(TAG)"

deploy: ## Tag origin/main v<version> once CI is green there, and push the tag
	scripts/cut-release.sh --yes

clean: ## Remove build products, the server's source and Gradle's project cache
	rm -rf build app/build .gradle .kotlin
