.PHONY: *

# Kotlin/Native target of this machine: `make test` and the examples run its CLI
NATIVE_HOST_Darwin_arm64 := macosArm64
NATIVE_HOST_Darwin_x86_64 := macosX64
NATIVE_HOST_Linux_x86_64 := linuxX64
NATIVE_HOST := $(NATIVE_HOST_$(shell uname -s)_$(shell uname -m))

# The first command will be invoked with `make` only and should be `all`
# Formatting comes first so the build's spotlessCheck passes; `make format` also formats the examples.
all: format-wirespec build image test example verify

build: build-wirespec build-site

build-site:
	(cd src/site && make build)

# Native builds only the host and linuxX64, whose CLI goes into the Docker image; CI covers the
# other targets. Off a Linux host the linuxX64 tests can't run, so their binaries aren't linked.
build-wirespec:
	./gradlew -Pwirespec.nativeTargets=$(NATIVE_HOST),linuxX64 build $(if $(filter linuxX64,$(NATIVE_HOST)),,-x linuxX64Test) && \
	(cd src/ide/vscode && npm i --prefer-offline --no-audit --no-fund && npm run build)

clean:
	$(shell pwd)/scripts/clean.sh

compile:
	./gradlew assemble

# Needs only Docker. The apps have to start; the tests of maven-spring-avro start containers, so they run after its build.
example:
	docker compose -f examples/compose.yaml --profile tests build
	docker compose -f examples/compose.yaml run --rm maven-spring-avro
	docker compose -f examples/compose.yaml up --wait
	docker compose -f examples/compose.yaml down

format:
	./gradlew spotlessApply formatExamples

format-wirespec:
	./gradlew spotlessApply

image:
	$(shell pwd)/scripts/image.sh

jvm:
	./gradlew jvmTest

local:
	$(shell pwd)/scripts/local.sh

publish:
	./gradlew -Pwirespec.nativeTargets=macosX64,macosArm64,linuxX64,mingwX64 publish

test:
	$(shell pwd)/scripts/test.sh

update:
	npm install -g @vscode/vsce

verify:
	./gradlew :src:verify:allTests -Pverify

yolo:
	./gradlew publishToMavenLocal yoloExamples
