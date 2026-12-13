package app.unsaid.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.unsaid.ui.theme.U

@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null,
) {
    Button(
        onClick, modifier.heightIn(min = 54.dp), enabled = enabled, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = U.colors.primary, contentColor = U.colors.onPrimary,
            disabledContainerColor = U.colors.surfaceVariant, disabledContentColor = U.colors.textSecondary,
        ),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { ButtonContent(text, icon) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 54.dp), enabled = enabled, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, U.colors.border),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = U.colors.textPrimary, disabledContentColor = U.colors.textSecondary),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { ButtonContent(text, icon) }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, destructive: Boolean = false, enabled: Boolean = true) {
    TextButton(
        onClick, modifier.defaultMinSize(minHeight = 48.dp), enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) U.colors.error else U.colors.primaryGlow),
    ) { Text(text) }
}

@Composable
private fun RowScope.ButtonContent(text: String, icon: ImageVector?) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp)) }
    Text(text, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
}

