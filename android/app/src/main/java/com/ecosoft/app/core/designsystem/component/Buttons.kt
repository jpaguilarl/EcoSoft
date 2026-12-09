package com.ecosoft.app.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.LocalEcoDarkTheme

/** Pill CTA, 56 dp, primary/onPrimary, optional 20 dp spinner. */
@Composable
fun EcoPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    fullWidth: Boolean = false,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val useAccent = emphasized && LocalEcoDarkTheme.current
    val buttonText = if (useAccent) colors.onTertiary else colors.onPrimary
    Button(
        onClick = onClick,
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 56.dp),
        enabled = enabled && !loading,
        shape = EcoShape.full,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (useAccent) colors.tertiary else colors.primary,
            contentColor = buttonText,
            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(20.dp)
                    .semantics { contentDescription = "Cargando" },
                color = buttonText,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(EcoSpacing.sm))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(EcoSpacing.sm))
        }
        Text(text = text, style = EcoType.labelLg)
    }
}

/** Outlined 56 dp secondary action, outline border, primary label. */
@Composable
fun EcoSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    fullWidth: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    val actionColor = if (LocalEcoDarkTheme.current) colors.tertiary else colors.primary
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 56.dp),
        enabled = enabled && !loading,
        shape = EcoShape.full,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = actionColor,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(20.dp)
                    .semantics { contentDescription = "Cargando" },
                color = actionColor,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(EcoSpacing.sm))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(EcoSpacing.sm))
        }
        Text(text = text, style = EcoType.labelLg)
    }
}

/** Small textual action used inside banners and dialogs (48 dp target). */
@Composable
fun EcoTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = EcoSpacing.minTouchTarget),
        enabled = enabled,
        shape = EcoShape.default,
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (LocalEcoDarkTheme.current) colors.tertiary else colors.primary,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(text = text, style = EcoType.labelLg)
        }
    }
}
