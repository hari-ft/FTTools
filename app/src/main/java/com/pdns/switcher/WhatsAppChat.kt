package com.pdns.switcher

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WhatsAppChat {
    private const val PREFS = "whatsapp_chat"
    private const val KEY_RECENT = "recent"
    private const val KEY_CODE = "country_code"
    private const val MAX_RECENT = 20

    fun normalize(countryCode: String, input: String): String? {
        val trimmed = input.trim()
        val digits = trimmed.filter(Char::isDigit)
        val code = countryCode.filter(Char::isDigit)
        val full = when {
            trimmed.startsWith("+") -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.length == 11 && digits.startsWith("0") -> code + digits.drop(1)
            digits.length <= 10 -> code + digits
            else -> digits
        }
        return full.takeIf { it.length in 8..15 }
    }

    fun open(ctx: Context, number: String): Boolean {
        val uri = Uri.parse("https://wa.me/$number")
        for (pkg in listOf("com.whatsapp", null)) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).apply { pkg?.let(::setPackage) })
                remember(ctx, number)
                return true
            } catch (_: ActivityNotFoundException) {
            }
        }
        return false
    }

    fun saveToContacts(ctx: Context, number: String) {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.PHONE, "+$number")
            putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
        }
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "No contacts app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun canReadContacts(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun contactName(ctx: Context, number: String): String? {
        if (!canReadContacts(ctx)) return null
        val lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode("+$number"))
        return runCatching {
            ctx.contentResolver.query(lookup, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    fun recent(ctx: Context): List<String> =
        prefs(ctx).getString(KEY_RECENT, "").orEmpty().split(',').filter { it.isNotBlank() }

    fun forget(ctx: Context, number: String) {
        prefs(ctx).edit().putString(KEY_RECENT, (recent(ctx) - number).joinToString(",")).apply()
    }

    fun countryCode(ctx: Context): String = prefs(ctx).getString(KEY_CODE, "91").orEmpty()

    fun setCountryCode(ctx: Context, code: String) {
        prefs(ctx).edit().putString(KEY_CODE, code).apply()
    }

    private fun remember(ctx: Context, number: String) {
        val list = (listOf(number) + recent(ctx).filterNot { it == number }).take(MAX_RECENT)
        prefs(ctx).edit().putString(KEY_RECENT, list.joinToString(",")).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

@Composable
fun WhatsAppChatScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var code by rememberSaveable { mutableStateOf(WhatsAppChat.countryCode(ctx)) }
    var number by rememberSaveable { mutableStateOf("") }
    var recent by remember { mutableStateOf(WhatsAppChat.recent(ctx)) }
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    var canReadContacts by remember { mutableStateOf(WhatsAppChat.canReadContacts(ctx)) }
    val normalized = WhatsAppChat.normalize(code, number)
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canReadContacts = granted
    }

    LaunchedEffect(resumeTick, recent, canReadContacts) {
        canReadContacts = WhatsAppChat.canReadContacts(ctx)
        names = withContext(Dispatchers.IO) {
            recent.mapNotNull { n -> WhatsAppChat.contactName(ctx, n)?.let { n to it } }.toMap()
        }
    }

    fun start(target: String) {
        if (WhatsAppChat.open(ctx, target)) {
            recent = WhatsAppChat.recent(ctx)
        } else {
            Toast.makeText(ctx, "WhatsApp isn't installed", Toast.LENGTH_SHORT).show()
        }
    }

    ToolScaffold(title = Tool.WhatsAppChat.title, onBack = onBack, tool = Tool.WhatsAppChat) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = code,
                                onValueChange = {
                                    code = it.filter(Char::isDigit).take(4)
                                    WhatsAppChat.setCountryCode(ctx, code)
                                },
                                label = { Text("Code") },
                                prefix = { Text("+") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(96.dp),
                            )
                            OutlinedTextField(
                                value = number,
                                onValueChange = { number = it.filter { c -> c.isDigit() || c in "+ -()" }.take(20) },
                                label = { Text("Phone number") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                trailingIcon = {
                                    IconButton(onClick = { pasteInto(ctx)?.let { number = it } }) {
                                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste number")
                                    }
                                },
                                isError = number.isNotBlank() && normalized == null,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            onClick = { normalized?.let(::start) },
                            enabled = normalized != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(normalized?.let { "Open chat with +$it" } ?: "Open chat")
                        }
                    }
                }
            }
            item {
                Text(
                    "The number isn't added to your contacts. A number that starts with + or 00 ignores the code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (recent.isNotEmpty()) {
                item {
                    Row(Modifier.padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "History",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (!canReadContacts) {
                            TextButton(onClick = { askContacts.launch(Manifest.permission.READ_CONTACTS) }) {
                                Text("Show contact names")
                            }
                        }
                    }
                }
                items(recent, key = { it }) { item ->
                    val name = names[item]
                    Card(Modifier.fillMaxWidth().clickable { start(item) }) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(name ?: "+$item", style = MaterialTheme.typography.titleMedium)
                                if (name != null) {
                                    Text("+$item", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (name == null) {
                                IconButton(onClick = { WhatsAppChat.saveToContacts(ctx, item) }) {
                                    Icon(Icons.Rounded.PersonAdd, contentDescription = "Save +$item to contacts")
                                }
                            }
                            IconButton(onClick = {
                                WhatsAppChat.forget(ctx, item)
                                recent = WhatsAppChat.recent(ctx)
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove +$item")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun pasteInto(ctx: Context): String? {
    val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(ctx).toString().filter { it.isDigit() || it == '+' }.takeIf { it.isNotEmpty() }
}
