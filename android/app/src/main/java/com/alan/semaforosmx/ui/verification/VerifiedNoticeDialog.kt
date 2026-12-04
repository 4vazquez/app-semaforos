package com.alan.semaforosmx.ui.verification

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alan.semaforosmx.R

/**
 * Aviso único de verificación aprobada (SPEC §6.9): pop-up temporal que se
 * muestra UNA sola vez por solicitud aprobada (la decisión de mostrarlo es
 * de [com.alan.semaforosmx.data.VerificationNoticePolicy]).
 *
 * Cualquier cierre (botón «Entendido», atrás o toque fuera) invoca
 * [onDismiss]: el llamador debe marcar la solicitud como avisada
 * ([com.alan.semaforosmx.data.VerificationNoticePrefs]) para que el aviso
 * no se repita.
 */
@Composable
fun VerifiedNoticeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.verification_approved))
        },
        text = {
            Text(text = stringResource(R.string.verification_approved_body))
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.verification_notice_ok))
            }
        }
    )
}
