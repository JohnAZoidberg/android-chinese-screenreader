# Day-to-day build/debug workflow, so nobody has to remember the
# adb/gradle incantations (see README.md for the one-time SDK setup).
#
#   make build        gradle assembleDebug
#   make test         run the unit tests (pinyin/zhuyin converters)
#   make flash        build + install + launch on the connected phone
#   make enable       turn the DianDu accessibility service on via adb
#   make screenshot   grab the phone's screen into /tmp, print the path
#   make log          follow the app's crashes/ANRs/log lines
#   make pair CODE=123456   one-time wireless-debugging pairing
#   make connect      attach to the phone over Wi-Fi (after pairing once)
#
# adb is taken from PATH with the ~/Android/Sdk install as fallback. With
# several devices attached, pick one with SERIAL=..., e.g.
#   make screenshot SERIAL=192.168.1.185:33237

ANDROID_HOME ?= $(HOME)/Android/Sdk
ADB ?= $(shell command -v adb 2>/dev/null || echo $(ANDROID_HOME)/platform-tools/adb)

# adb target: explicit SERIAL, else whatever single device is attached.
ADB_S = $(ADB) $(if $(SERIAL),-s $(SERIAL))

APP = app.diandu
SERVICE = $(APP)/$(APP).ReaderService
APK = app/build/outputs/apk/debug/app-debug.apk

.PHONY: help build test flash install run stop enable disable screenshot log crash connect pair devices

help:
	@sed -n 's/^#   /  /p' Makefile

build:
	./gradlew :app:assembleDebug

test:
	./gradlew :app:testDebugUnitTest

flash: build install run

install:
	$(ADB_S) install -r $(APK)

run:
	$(ADB_S) shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $(APP)

stop:
	$(ADB_S) shell am force-stop $(APP)

# Toggle the accessibility service without digging through Settings.
# `enable` appends to whatever services are already on; `disable` removes
# only ours.
enable:
	@cur=$$($(ADB_S) shell settings get secure enabled_accessibility_services </dev/null | tr -d '\r'); \
	case "$$cur" in \
	  *$(SERVICE)*) echo "already enabled";; \
	  ""|null) $(ADB_S) shell settings put secure enabled_accessibility_services $(SERVICE);; \
	  *) $(ADB_S) shell settings put secure enabled_accessibility_services "$$cur:$(SERVICE)";; \
	esac; \
	$(ADB_S) shell settings put secure accessibility_enabled 1

disable:
	@cur=$$($(ADB_S) shell settings get secure enabled_accessibility_services </dev/null | tr -d '\r'); \
	new=$$(echo "$$cur" | tr ':' '\n' | grep -v "^$(SERVICE)$$" | paste -sd: -); \
	if [ -n "$$new" ]; then \
	  $(ADB_S) shell settings put secure enabled_accessibility_services "$$new"; \
	else \
	  $(ADB_S) shell settings delete secure enabled_accessibility_services; \
	fi

# Timestamped so repeated shots during a session don't overwrite each other.
screenshot:
	@out=/tmp/diandu-$$(date +%H%M%S).png; \
	$(ADB_S) exec-out screencap -p > $$out && echo $$out

# Follow the signals that matter: crashes, ANRs on this app, our own log
# lines. -T 1 starts at "now" rather than replaying the whole buffer.
log:
	$(ADB_S) logcat -T 1 | grep --line-buffered -E \
	  "FATAL EXCEPTION|AndroidRuntime: Caused|Fatal signal|ANR in $(APP)|DianDu|diandu"

# The most recent crash/ANR verdicts, for when the app already died.
crash:
	$(ADB_S) logcat -d -b crash | grep -B2 -A20 "FATAL EXCEPTION" | tail -40 || true
	$(ADB_S) logcat -d | grep -A3 "ANR in $(APP)" | tail -20 || true

# Wireless debugging. Pairing is one-time per machine: enable Developer
# options > Wireless debugging > "Pair device with pairing code" on the
# phone, then `make pair CODE=<the 6 digits>`. From then on `make connect`
# suffices whenever phone and machine share a network - the ports are
# discovered over mDNS, so they may change between sessions without mattering.
connect:
	@if $(ADB) devices | awk 'NR>1 && $$2=="device"' | grep -q .; then \
	  echo "already connected:"; $(ADB) devices | sed 1d; exit 0; \
	fi; \
	port=$$($(ADB) mdns services | awk '/_adb-tls-connect/ {print $$NF}' | head -1); \
	test -n "$$port" || { echo "no phone advertising wireless debugging found (same Wi-Fi? toggle Wireless debugging?)"; exit 1; }; \
	$(ADB) connect $$port

pair:
	@test -n "$(CODE)" || { echo "usage: make pair CODE=123456 (from the phone's pairing dialog)"; exit 1; }
	@port=$$($(ADB) mdns services | awk '/_adb-tls-pairing/ {print $$NF}' | head -1); \
	test -n "$$port" || { echo "no pairing service found - is the pairing dialog open on the phone?"; exit 1; }; \
	$(ADB) pair $$port $(CODE)

devices:
	$(ADB) devices -l
