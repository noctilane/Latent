package com.byeonggon.latent.ui.viewer

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.byeonggon.latent.R

/** The long side typed in for a shared copy, beside the fixed sizes of the share menu. */
internal object ShareSize {
    /** The bounds of the field, not of a picture: a picture smaller than the side typed is shared at its own size. */
    const val MIN = 100
    const val MAX = 20_000

    /**
     * Whether the field takes [typed] as it is: digits only, no more than [MAX] has. Anything else, typed or pasted, is
     * refused whole rather than cut down to digits, so that "16.5" never becomes 165 nor "123456" 12345.
     */
    fun fieldTakes(typed: String): Boolean = typed.length <= MAX.toString().length && typed.all { it in '0'..'9' }

    /** The side [text] asks for, or null where it is not a whole number from [MIN] to [MAX]. */
    fun parse(text: String): Int? {
        val digits = text.trim()
        if (digits.isEmpty() || digits.length > 6 || !digits.all { it in '0'..'9' }) return null
        return digits.toInt().takeIf { it in MIN..MAX }
    }
}

/** Asks for the long side of a shared copy; [onShare] gets it once it is in range. */
@Composable
internal fun ShareSizeDialog(onShare: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val side = ShareSize.parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_size_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { typed -> if (ShareSize.fieldTakes(typed)) text = typed },
                singleLine = true,
                label = { Text(stringResource(R.string.share_size_pixels)) },
                supportingText = { Text(stringResource(R.string.share_size_range, ShareSize.MIN, ShareSize.MAX)) },
                isError = text.isNotEmpty() && side == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { side?.let(onShare) }),
                modifier = Modifier.testTag("share_size"),
            )
        },
        confirmButton = { TextButton(onClick = { side?.let(onShare) }, enabled = side != null) { Text(stringResource(R.string.share)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
