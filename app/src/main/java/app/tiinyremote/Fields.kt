package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.List
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import android.content.Context

// Fields and menus of the settings pages.

@Composable
internal fun SecretField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth()) {
    var visible by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Shown: no screenshots meanwhile (5.8.21). With the app lock on, 👁 Show asks the phone's unlock first.
    SecureWhile(visible)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ClearX(value.isNotEmpty(), { onChange("") })
                // ⧉ Copy: marked sensitive, cleared from the clipboard after 60 s.
                if (visible && value.isNotEmpty()) TextButton(onClick = { Clip.copy(ctx, value, label, secret = true) }, modifier = Modifier.hint("Copy")) { Text("⧉") }
                TextButton(onClick = {
                    var c: android.content.Context? = ctx
                    while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
                    val act = c as? androidx.fragment.app.FragmentActivity
                    when {
                        visible -> visible = false
                        !Store(ctx).load().appLock -> visible = true
                        act != null -> AppLock.confirm(act, "Show $label") { visible = true }
                        // The lock is on but can't be asked here: not shown (never shown without it).
                        else -> WhyOff.say(ctx, "Open it where the app lock can be asked")
                    }
                }) { BtnLabel(if (visible) "Hide" else "Show", symbol = "👁", note = "Show or hide what's typed here") }
            }
        },
    )
}

@Composable
internal fun SettingDropdown(
    label: String, options: List<Pair<String, String>>, selected: String,
    /** The button's text for the chosen option, when the menu's own (with its explanation) is too long; null: the menu's. */
    shown: ((String) -> String)? = null,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton( /* value chip */ onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            val text = shown?.invoke(selected) ?: options.firstOrNull { it.first == selected }?.second?.replace(MENU_TAIL, "") ?: selected
            Text((if (label.isBlank()) "" else "$label: ") + "$text  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((v, l) in options) {
                // A heading inside the menu (5.8.87): said, not chosen.
                if (v == MENU_HEADING) Text(l, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.card, vertical = Space.tight))
                else WideMenuItem(text = {
                    // What stands after MENU_TAIL (a model's marks) is never cut: the part before it gives way.
                    if (MENU_TAIL in l) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.substringBefore(MENU_TAIL), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(l.substringAfter(MENU_TAIL), maxLines = 1, softWrap = false)
                    } else Text(l, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }, onClick = { onSelect(v); open = false })
            }
        }
    }
}

/** The value of a [SettingDropdown] option that is a heading inside the menu, not a choice. */
internal const val MENU_HEADING = "\u0001heading"

/** Inside a [SettingDropdown] option's text: what follows is kept whole when the line is too long (the text before it is cut with "…"). */
internal const val MENU_TAIL = "\u0002"
