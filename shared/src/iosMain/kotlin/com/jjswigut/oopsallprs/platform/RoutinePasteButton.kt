package com.jjswigut.oopsallprs.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.Foundation.NSSelectorFromString
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UILabel
import platform.UIKit.UIModalPresentationPageSheet
import platform.UIKit.UIPasteConfigurationSupportingProtocol
import platform.UIKit.UIPasteControl
import platform.UIKit.UIPasteControlConfiguration
import platform.UIKit.UIPasteControlDisplayMode.UIPasteControlDisplayModeLabelOnly
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewAlignmentCenter
import platform.UIKit.UITextView
import platform.UIKit.setAccessibilityLabel
import platform.UIKit.UIViewController
import platform.UIKit.UILayoutConstraintAxisHorizontal
import platform.UIKit.UILayoutConstraintAxisVertical

@Composable
internal actual fun RoutinePasteButton(
    handoff: RoutineExchangeHandoff?,
    enabled: Boolean,
    onPaste: (String?) -> Unit
) {
    val background = FitTheme.colors.surface.toUIColor()
    val foreground = FitTheme.colors.onSurface.toUIColor()
    FitButton(
        text = "Paste from clipboard",
        onClick = {
            handoff?.showPastePrompt(RoutinePasteViewController(background, foreground, onPaste))
        },
        enabled = enabled && handoff != null,
        style = FitButtonStyle.Secondary
    )
}

@OptIn(ExperimentalForeignApi::class)
internal class RoutinePasteViewController(
    private val background: UIColor,
    private val foreground: UIColor,
    private val onPaste: (String?) -> Unit
) : UIViewController(nibName = null, bundle = null) {
    private val templateText = UITextView()

    override fun viewDidLoad() {
        super.viewDidLoad()
        modalPresentationStyle = UIModalPresentationPageSheet
        view.backgroundColor = background

        val label = UILabel().apply {
            text = "Paste the template JSON"
            textColor = foreground
            numberOfLines = 0
        }
        templateText.apply {
            textColor = foreground
            backgroundColor = foreground.colorWithAlphaComponent(0.08)
            layer.cornerRadius = 8.0
            setAccessibilityLabel("Template JSON")
        }
        val paste = UIPasteControl(UIPasteControlConfiguration().apply {
            displayMode = UIPasteControlDisplayModeLabelOnly
        }).apply {
            target = templateText as? UIPasteConfigurationSupportingProtocol
        }
        val useText = actionButton("Use template text", "useTemplateText")
        val cancel = actionButton("Cancel", "closePasteSheet")
        val actions = UIStackView(arrangedSubviews = listOf(paste, useText)).apply {
            axis = UILayoutConstraintAxisHorizontal
            alignment = UIStackViewAlignmentCenter
            spacing = 16.0
        }
        val stack = UIStackView(arrangedSubviews = listOf(label, templateText, actions, cancel)).apply {
            axis = UILayoutConstraintAxisVertical
            alignment = UIStackViewAlignmentCenter
            spacing = 16.0
            translatesAutoresizingMaskIntoConstraints = false
        }
        view.addSubview(stack)
        NSLayoutConstraint.activateConstraints(listOf(
            stack.centerXAnchor.constraintEqualToAnchor(view.centerXAnchor),
            stack.topAnchor.constraintEqualToAnchor(view.safeAreaLayoutGuide.topAnchor, constant = 24.0),
            stack.leadingAnchor.constraintEqualToAnchor(view.layoutMarginsGuide.leadingAnchor),
            stack.trailingAnchor.constraintEqualToAnchor(view.layoutMarginsGuide.trailingAnchor),
            templateText.widthAnchor.constraintEqualToAnchor(stack.widthAnchor),
            templateText.heightAnchor.constraintEqualToConstant(124.0),
            paste.widthAnchor.constraintGreaterThanOrEqualToConstant(100.0),
            paste.heightAnchor.constraintGreaterThanOrEqualToConstant(48.0),
            useText.heightAnchor.constraintGreaterThanOrEqualToConstant(44.0),
            cancel.heightAnchor.constraintGreaterThanOrEqualToConstant(44.0)
        ))
    }

    private fun actionButton(title: String, action: String): UIButton =
        UIButton.buttonWithType(UIButtonTypeSystem).apply {
            setTitle(title, forState = 0u)
            setTitleColor(foreground, forState = 0u)
            addTarget(
                this@RoutinePasteViewController,
                action = NSSelectorFromString(action),
                forControlEvents = UIControlEventTouchUpInside
            )
        }

    @ObjCAction
    fun useTemplateText() {
        val text = templateText.text?.takeIf { it.isNotBlank() } ?: return
        dismissViewControllerAnimated(true) { onPaste(text) }
    }

    @ObjCAction
    fun closePasteSheet() {
        dismissViewControllerAnimated(true, completion = null)
    }
}

private fun Color.toUIColor(): UIColor =
    UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())
