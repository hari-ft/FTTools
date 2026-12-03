# WhatsApp Chat

An FTTools tool that opens a WhatsApp chat with any phone number without adding it to your contacts.

## Using it

1. Open **WhatsApp Chat** from the FTTools home screen.
2. Check the country code (91 by default; it's remembered) and type or paste the number. The paste button reads the number from the clipboard.
3. Tap **Open chat with +…**. WhatsApp opens on that chat, where you type and send as usual.

Numbers are understood like this:

| You type | Opens |
|---|---|
| `98765 43210` | +91 98765 43210 (the code is added) |
| `098765 43210` | +91 98765 43210 (the leading 0 is dropped) |
| `+44 7700 900123` or `0044 7700 900123` | +44 7700 900123 (the code field is ignored) |

## History

The last 20 numbers you opened are listed under **History**, newest first.

- Tap a number to open its chat again; × removes it from the list.
- Numbers already in your contacts show the contact's name, with the number below. Tap **Show contact names** once and allow contacts access for this.
- Numbers that aren't saved have a **Save to contacts** button (person with +). It opens your contacts app with the number filled in, where you add a name and save.

## Limits

- Needs WhatsApp installed. If it isn't, the link opens in another app that handles `wa.me` links, if any.
- WhatsApp decides whether the number has an account; if not, it says so.

## Permissions

| Permission | Why |
|---|---|
| Contacts (optional) | Only to show the names of saved numbers in History. Without it, numbers are shown. |

Saving a contact uses your contacts app, so it needs no permission. FTTools only asks WhatsApp to open a `https://wa.me/<number>` link; it doesn't use the internet itself.

## Code

| File | Purpose |
|---|---|
| `WhatsAppChat.kt` | Number handling, opening WhatsApp, saving to contacts, contact names, history and the tool screen |
