# SENDRO security design

This document records the security requirements for peer pairing and transport protection. It is a design baseline, not a statement that these protections are already implemented.

## Current security state

The current transfer protocol is not encrypted and does not cryptographically authenticate the remote device. The receiver's Accept action is a consent gate, not sender authentication. SHA-256 detects accidental content corruption but does not authenticate the sender or prevent deliberate replacement of both content and digest.

Do not use the current preview to transfer sensitive or confidential files.

## Threat model

SENDRO should assume that:

- Other devices may be present on the same Wi-Fi network.
- Local network discovery responses and advertised device names are untrusted input.
- An attacker may attempt to impersonate a nearby SENDRO receiver or sender.
- A network may be monitored, modified, interrupted, or shared with untrusted clients.
- A user may accidentally approve a request from an unexpected device.

The design should protect file contents and transfer metadata in transit, authenticate the paired peer, and preserve explicit user consent for each incoming transfer.

## Required pairing flow

1. A receiver explicitly enters Receive mode and creates a short-lived pairing session.
2. SENDRO generates a cryptographically random, single-use pairing secret with a short expiry. It must not be derived from a device name, IP address, timestamp, or other predictable value.
3. The pairing secret is conveyed through a QR code or an equivalent deliberate out-of-band action. It must never be broadcast in mDNS or sent in clear text as a network discovery field.
4. The connecting device proves possession of the pairing secret as part of an authenticated handshake.
5. Both devices display a stable peer identity/fingerprint and require confirmation when establishing a new trust relationship.
6. Pairing secrets are invalidated after use, expiry, cancellation, or receiver shutdown. Rate limits and bounded retries are required.

A QR code is a way to transfer pairing material; scanning a QR code alone is not proof of identity.

## Transport protection requirements

- Use a maintained platform TLS implementation with TLS 1.3 where supported; do not implement cryptographic primitives or a custom encryption protocol.
- Authenticate the peer as part of the handshake. Do not accept arbitrary certificates or silently fall back to plaintext.
- Bind the authenticated session to the pairing exchange and the displayed peer identity.
- Fail closed if encryption, peer authentication, or protocol negotiation fails.
- Apply equivalent security properties to Wi-Fi and Bluetooth transports. Bluetooth pairing at the operating-system level is not a substitute for SENDRO application-level peer authentication.
- Keep integrity checks for detecting storage or transfer errors, but do not describe an unkeyed digest as authentication.

## Consent and user experience

- Keep per-transfer Accept and Reject controls even after pairing.
- Show the peer's confirmed device name and identity context before approval.
- Never auto-accept files solely because a device was previously paired or discovered nearby.
- Keep request expiry, cancellation, and clear transfer progress visible.
- Do not expose pairing secrets in logs, notifications, analytics, or transfer history.

## Implementation and verification gates

Before describing SENDRO as secure or enabling sensitive-file use:

- Implement and review the pairing handshake and TLS configuration.
- Add tests for expired, reused, malformed, and incorrect pairing secrets.
- Add tests proving that unauthenticated peers and plaintext/downgrade attempts are rejected.
- Verify that peer identity is bound to the authenticated session and cannot be changed by discovery metadata.
- Test cancellation, reconnect, and receiver restart behavior on both transports.
- Perform independent security review and real-device testing across supported Android versions.

Until all gates pass, release notes and UI must continue to state that transfers are not end-to-end encrypted and peers are not cryptographically authenticated.
