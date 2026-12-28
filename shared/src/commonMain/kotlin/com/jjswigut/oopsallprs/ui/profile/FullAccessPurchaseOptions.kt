package com.jjswigut.oopsallprs.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jjswigut.oopsallprs.domain.model.FullAccessOfferState
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText

internal const val FULL_ACCESS_BENEFITS_SUMMARY =
    "Unlimited workout logging and linked backup sync."

internal const val FULL_ACCESS_FREE_DATA_REASSURANCE =
    "Your history, export, and manual backups stay free."

@Composable
internal fun FullAccessPurchaseOptions(
    access: ProfileFullAccessStatus,
    onPurchase: () -> Unit,
    onRestore: () -> Unit,
    onRetry: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
        FoundationText(
            FULL_ACCESS_BENEFITS_SUMMARY,
            style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
        )
        FoundationMutedText(FULL_ACCESS_FREE_DATA_REASSURANCE)
        FoundationMutedText(
            if (access.offerState is FullAccessOfferState.Available) "Lifetime access. No subscription."
            else "Lifetime access. One-time purchase, no subscription."
        )
        when (access.offerState) {
            FullAccessOfferState.Loading -> {
                FitButton(
                    text = if (access.isStoreBusy) "Working..." else "Checking store price...",
                    onClick = onPurchase,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                    style = FitButtonStyle.Secondary
                )
            }
            is FullAccessOfferState.Available -> {
                FitButton(
                    text = when {
                        access.hasPendingPurchase -> "Purchase pending"
                        access.isStoreBusy -> "Working..."
                        else -> "Unlock for ${access.offerLabel}"
                    },
                    onClick = onPurchase,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = access.canPurchase,
                    style = FitButtonStyle.Primary
                )
                if (access.termsLabel.isNotBlank()) FoundationMutedText(access.termsLabel)
            }
            is FullAccessOfferState.Unavailable -> {
                FoundationMutedText(purchaseOfferMessage(access.offerState))
                FitButton(
                    text = "Retry store connection",
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !access.isStoreBusy,
                    style = FitButtonStyle.Primary
                )
            }
        }
        FitButton(
            text = if (access.isStoreBusy && access.activeStoreOperation == FullAccessStoreOperation.RESTORE) {
                "Restoring purchases..."
            } else "Restore purchase",
            onClick = onRestore,
            modifier = Modifier.fillMaxWidth(),
            enabled = !access.isStoreBusy,
            style = FitButtonStyle.Secondary
        )
        FoundationMutedText("Restore using the same store account you purchased with.")
        val operationMessage = access.storeOperationError
            ?: access.storeMessage
            ?: access.error?.takeIf { access.hasPendingPurchase }
        operationMessage?.let {
            val customerMessage = purchaseOperationMessage(it)
            if (access.storeOperationError != null && !access.hasPendingPurchase) {
                FoundationText(
                    customerMessage,
                    style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)
                )
            } else {
                FoundationMutedText(customerMessage)
            }
        }
    }
}

internal fun purchaseOfferMessage(offerState: FullAccessOfferState): String =
    when (offerState) {
        FullAccessOfferState.Loading -> "Checking the store price..."
        is FullAccessOfferState.Available -> offerState.offer.termsLabel
        is FullAccessOfferState.Unavailable -> "The store isn't available right now. Try again in a moment."
    }

internal fun purchaseOperationMessage(error: String): String =
    when {
        error.isPendingPurchaseMessage() ->
            "The store hasn't confirmed this purchase yet. Use Restore purchase to check again. Don't buy again while it's pending."
        error.contains("purchase restored", ignoreCase = true) -> "Lifetime purchase restored."
        error.contains("no lifetime purchase", ignoreCase = true) ->
            "No purchase was found for this store account. Check the account you purchased with and try again."
        error.contains("did not unlock", ignoreCase = true) ->
            "The purchase hasn't unlocked access yet. Use Restore purchase to check again."
        error.contains("in progress", ignoreCase = true) && error.contains("restore", ignoreCase = true) ->
            "Checking your store account for a purchase..."
        error.contains("in progress", ignoreCase = true) -> "Purchase in progress..."
        error.contains("restore", ignoreCase = true) && error.contains("cancel", ignoreCase = true) ->
            "Restore was canceled. You can try again."
        error.contains("cancel", ignoreCase = true) -> "The purchase was canceled. You can try again."
        error.contains("restore", ignoreCase = true) ->
            "We couldn't restore a purchase. Check your store account and try again."
        else -> "The store couldn't complete that request. Try again in a moment."
    }
