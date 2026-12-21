package com.jjswigut.oopsallprs.ui.profile

import com.jjswigut.oopsallprs.domain.model.FullAccessOfferState
import com.jjswigut.oopsallprs.domain.model.FullAccessStoreOffer
import com.jjswigut.oopsallprs.domain.model.FullAccessState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FullAccessPurchaseOptionsTest {
    @Test
    fun lifetimeUnlockStatesTheImplementedPaidValue() {
        assertEquals(
            "Unlimited workout logging and linked backup sync.",
            FULL_ACCESS_BENEFITS_SUMMARY
        )
        assertEquals("Your history, export, and manual backups stay free.", FULL_ACCESS_FREE_DATA_REASSURANCE)
    }

    @Test
    fun unavailableOfferUsesActionableCustomerCopy() {
        assertEquals(
            "The store isn't available right now. Try again in a moment.",
            purchaseOfferMessage(FullAccessOfferState.Unavailable("Service connection is disconnected."))
        )
    }

    @Test
    fun availableOfferKeepsTheStoreTerms() {
        val offer = FullAccessStoreOffer(
            title = "Lifetime unlock",
            priceLabel = "$9.99",
            termsLabel = "One-time purchase"
        )

        assertEquals("One-time purchase", purchaseOfferMessage(FullAccessOfferState.Available(offer)))
    }

    @Test
    fun purchaseOperationMessagesNeverExposePlatformDiagnostics() {
        assertEquals(
            "We couldn't restore a purchase. Check your store account and try again.",
            purchaseOperationMessage("Could not restore Google Play purchases. Service connection is disconnected.")
        )
        assertEquals("The purchase was canceled. You can try again.", purchaseOperationMessage("User canceled purchase"))
        assertEquals("Purchase in progress...", purchaseOperationMessage("Purchase in progress"))
        assertEquals(
            "Checking your store account for a purchase...",
            purchaseOperationMessage("Restore in progress")
        )
        assertEquals(
            "The store hasn't confirmed this purchase yet. Use Restore purchase to check again. Don't buy again while it's pending.",
            purchaseOperationMessage("Google Play has not confirmed the purchase yet")
        )
        assertEquals("Lifetime purchase restored.", purchaseOperationMessage("Lifetime purchase restored."))
        assertEquals(
            "No purchase was found for this store account. Check the account you purchased with and try again.",
            purchaseOperationMessage("No lifetime purchase was found for this store account.")
        )
    }

    @Test
    fun pendingPurchaseRequiresRestoreInsteadOfAnotherPurchaseAttempt() {
        val offer = FullAccessOfferState.Available(
            FullAccessStoreOffer("Lifetime", "$9.99", "One-time purchase.")
        )
        val status = ProfileFullAccessStatus(
            access = FullAccessState(),
            offerState = offer,
            error = "Google Play has not confirmed this purchase yet."
        )

        assertTrue(status.hasPendingPurchase)
        assertFalse(status.canPurchase)
        assertTrue(purchaseOperationMessage(status.error.orEmpty()).contains("Restore purchase"))
    }
}
