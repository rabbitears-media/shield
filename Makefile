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
LIBS         := build/jniLibs/arm64-v8a
SERVER_LIB   := $(LIBS)/librabbitears.so
# scripts/ffmpeg.sh writes libffprobe.so beside it.
FFMPEG_LIB   := $(LIBS)/libffmpeg.so

# No Gradle daemon in CI, here or in the scripts: each job's machine goes with
# the job.
ifdef CI
export GRADLE_OPTS := -Dorg.gradle.daemon=false $(GRADLE_OPTS)
endif

.DEFAULT_GOAL := help
.PHONY: help deps server ffmpeg build run smoke test test-unit style format checks android-lint lint release deploy clean

help: ## Print this target list
	@grep -hE '^[a-z0-9-]+:.*##' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-16s %s\n", $$1, $$2}'

# Without Homebrew, JAVA_HOME and ANDROID_HOME name a JDK and an SDK that are
# already there, with sdkmanager, and Go, Node, cmake and pkg-config are on PATH.
deps: ## Install a JDK, the Android SDK and NDK, Go, Node, GNU make, cmake, pkg-config and shellcheck
ifneq ($(BREW),)
	brew list --formula openjdk@21 >/dev/null 2>&1 || brew install openjdk@21
	brew list --cask android-commandlinetools >/dev/null 2>&1 || brew install --cask android-commandlinetools
	$(ANDROID) sdk install $(SDK_PACKAGES)
	command -v go >/dev/null || brew install go
	command -v node >/dev/null || brew install node
	command -v gmake >/dev/null || brew install make
	command -v cmake >/dev/null || brew install cmake
	command -v pkg-config >/dev/null || brew install pkgconf
	command -v shellcheck >/dev/null || brew install shellcheck
else
	$(foreach p,$(SDK_PACKAGES),[ -d "$(ANDROID_HOME)/$(p)" ] || yes | "$(ANDROID_HOME)/cmdline-tools/latest/bin/sdkmanager" "$(subst /,;,$(p))" >/dev/null || exit;)
	command -v shellcheck >/dev/null || sudo apt-get install -y shellcheck
endif

$(SERVER_LIB): server-version scripts/server.sh
	scripts/server.sh $(LIBS)

$(FFMPEG_LIB): scripts/ffmpeg.sh
	scripts/ffmpeg.sh arm64-v8a $(LIBS)

server: $(SERVER_LIB) ## Cross-compile the server at server-version into build/jniLibs

ffmpeg: $(FFMPEG_LIB) ## Cross-compile ffmpeg and ffprobe, with libx264, libx265 and MediaCodec, into build/jniLibs

build: $(SERVER_LIB) $(FFMPEG_LIB) ## Unsigned debug APK in app/build/outputs/apk/debug, the server and ffmpeg packed in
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

smoke: build/app-debug.apk ## On the one running arm64 emulator or device: start the server from adb and after a reboot, each time until its health answers, then stop it cleanly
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

release: $(SERVER_LIB) $(FFMPEG_LIB) ## CI only, on a v* tag: build the release APK signed with the upload key into build/ (make release TAG=v0.1.5)
	ANDROID_BUILD_TOOLS="$(ANDROID_HOME)/build-tools/$(BUILD_TOOLS)" scripts/release.sh "$(TAG)"

deploy: ## Tag origin/main v<version> once CI is green there, and push the tag
	scripts/cut-release.sh --yes

clean: ## Remove build products, the server's and ffmpeg's sources and Gradle's project cache
	rm -rf build app/build .gradle .kotlin
