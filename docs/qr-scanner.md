# QR scanner

An FTTools tool that scans QR codes and barcodes, shows what each one contains with the right action for it, and creates QR codes. It's FTQR built into FTTools: the FTQR project stays separate, and this copy lives in `com.pdns.switcher.qr`.

Open **QR scanner** from the FTTools home screen. The back arrow at the top left returns to FTTools.

Everything runs on the phone, with no account and no internet access.

## Scanning
- Live camera scanning of QR codes and common barcodes (EAN, UPC, Code 128, Data Matrix, PDF417, Aztec and others)
- Scan from a gallery image, such as a screenshot of a QR code
- Torch, pinch-to-zoom, a zoom slider and tap-to-focus
- A short vibration when a code is found
- If camera permission is refused, the app explains why it needs it, and gallery scanning still works

## What it does with each type
| Type | Shows | Actions |
|---|---|---|
| Link | Domain in large type, full URL, safety warnings | Open (asks to confirm if there are warnings), copy, share |
| UPI payment | Payee name, UPI ID, amount, note | Choose app (Android's picker lists the installed UPI apps: GPay, PhonePe, Paytm, BHIM…), copy UPI ID |
| Wi-Fi | Network name, security type, password (hidden until tapped) | Connect, copy password |
| Contact (vCard / MECARD) | Name, organisation, phones, emails, address | Save contact, call, email |
| Phone | Number | Call, message, save |
| Email | Recipient, subject, message | Write email, copy address |
| SMS | Recipient, message | Send SMS |
| Location (`geo:`) | Place and coordinates | Open in maps |
| Event (iCalendar) | Title, start and end times, location | Add to calendar |
| Product barcode | Code and format | Search the web, copy |
| Text | The text | Copy, share, search |

You can see and copy the raw scanned content for every type.

## Link safety
FTQR never opens a link by itself. It warns when a link:
- uses `http://` (not encrypted)
- goes through a link shortener (bit.ly, tinyurl.com and others), which hides the real destination
- points to an IP address instead of a domain name
- uses look-alike characters in the domain (punycode / non-ASCII), which can imitate another site
- has text before an `@` that can disguise the real domain
- uses an unusual port, or is not a web link at all

## UPI payments
- Reads plain `upi://pay` QR codes as well as EMVCo / BharatQR merchant codes, finding the UPI ID inside them.
- **Paying:** FTQR never handles money. It passes the payment details to the UPI app you choose, and you confirm and enter your PIN there.
- **Fallback:** some UPI apps refuse payments started from another app, for example for personal (non-merchant) QR codes. When that happens, use **Copy UPI ID** and pay from inside the UPI app.

## History
- Every scan is saved on the phone. Scanning the same code again within a minute doesn't add a duplicate.
- QR codes you make in Create QR are saved too, marked **Created**, once you share, save or copy them. Typing in the form saves nothing. Sharing, saving or copying the same code again straight after just moves it to the top instead of adding a duplicate.
- You can search, filter by type or by **Created**, delete an entry (with undo) or clear everything.
- History from older versions is kept when the app updates (the database moves from version 1 to 2 by adding the `created` column).

## Create QR
- Build a QR code for text, a link, Wi-Fi, a contact, a phone number, an email, an SMS or a UPI payment.
- The preview updates as you type.
- You can share the image, save it to the gallery (`Pictures/FTQR`) or copy the text it encodes.
- A code you share, save or copy is added to History, marked **Created**. Tapping it there opens it like a scan.

## Permissions

| Permission | Why |
|---|---|
| `CAMERA` | Live scanning. It's optional: scanning from a gallery image works without it. |
| `VIBRATE` | The short vibration when a code is found |

Saving a created QR code to the gallery needs no permission on Android 10 and newer.

## Moving from the FTQR app

The scan history is stored per app, so scans saved in the separate FTQR app don't appear here. Once FTTools has the scanner, the FTQR app can be uninstalled; its history goes with it.

## Code

All files are under `app/src/main/java/com/pdns/switcher/qr/`, laid out as in FTQR:

| Folder | Contents |
|---|---|
| `QrTool.kt` | Entry point and navigation between the scanner, result, history and Create QR screens |
| `model/` | `ScanContent` and the other shared data types |
| `parse/` | Turns raw scanned text into `ScanContent`, plus link safety checks |
| `scanner/` | Camera screen, viewfinder, gallery decoding, haptics, permission panel |
| `result/` | Result screen and the actions that open other apps |
| `history/` | History screen |
| `generator/` | Create QR screen, QR encoder, payload builders, image export |
| `data/` | Room database (`ftqr.db`) and repository |
| `ui/` | Icons for each content type and relative time formatting; colours come from the FTTools theme |

The parser unit tests are in `app/src/test/java/com/pdns/switcher/qr/parse/`.
