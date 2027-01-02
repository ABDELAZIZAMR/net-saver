# Shabakaty

Shabakaty is an Android app for understanding and controlling home internet usage. It combines per-app traffic controls, family-device management, notifications, and supported Zyxel router controls in one Arabic-first interface.

**Latest version:** 3.7 (v24)

## What it does

- Shows daily, weekly, and monthly usage by app, with filters for Wi-Fi and mobile data.
- Blocks selected apps or applies daily data limits, schedules, profiles, and adaptive speed limits through a local on-device VPN.
- Tracks a home data quota and highlights the apps consuming the most data.
- Lets the family owner activate and manage any number of family devices using a family code.
- Sends signed family commands for data limits, allowed internet time, speed limits, and blocking.
- Reads supported Zyxel router devices and can block or unblock them with read-back verification.
- Supports Wi-Fi and guest-network password changes only when the router returns the required fields, then verifies the result by reading it back.
- Keeps an in-app notification history for limits, control changes, updates, and family activity.
- Shows today's usage and a progress bar in the persistent control notification.
- Supports self-updates from a fixed update file or from another family phone on the same Wi-Fi network.

## Latest update: v24

- Clearer, purpose-specific bottom-navigation icons.
- A cleaner **More** screen with expandable sections instead of stacked content.
- Redesigned notifications grouped by day, with filters, unread markers, and bulk actions.
- A persistent notification showing today's usage against the daily limit with a progress bar.
- Owner-controlled activation for one, two, three, or more family devices using the existing family code. Devices that are not activated cannot join the family dashboard or receive control commands.

## Privacy

Traffic control runs locally on the phone through Android's VPN service; Shabakaty does not route traffic through an external VPN server. Family synchronization is optional. When cloud synchronization is enabled, family summaries and commands are encrypted and signed with the family code. Router credentials are stored encrypted on the device and are never included in this repository.

## Requirements

- Android 10 or newer for per-app traffic control.
- Usage-access permission to read per-app usage.
- VPN consent to enforce blocking, limits, schedules, and speed controls.
- A supported Zyxel router for router features. The current router integration targets the Zyxel VMG3625-T50B.

## Build

The project is built with the included manual build script:

```bash
./build-manual.sh
```

Release signing is handled separately with `sign-release.sh`. Signing keys, passwords, and other secrets must never be committed to this repository.

## Status

Version 3.7 is the current development release. Core controls and the v24 interface changes are covered by unit tests, while router password changes, guest-network setup, and family-device control still require final verification on the owner's real router and phones.
