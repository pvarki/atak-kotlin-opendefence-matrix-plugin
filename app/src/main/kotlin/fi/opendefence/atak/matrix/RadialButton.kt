package fi.opendefence.atak.matrix

import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuButtonWidget
import com.atakmap.android.menu.MapMenuWidget
import gov.tak.api.widgets.IMapMenuButtonWidget
import gov.tak.platform.commons.graphics.Icon

/**
 * Adds a button to a radial menu ATAK is about to show, once. ATAK sizes and places a button by geometry its menu files
 * set, so the new one takes a neighbour's, or it draws on top of another button.
 */
internal fun addRadialButton(
    menu: MapMenuWidget,
    image: String?,
    click: IMapMenuButtonWidget.OnButtonClickHandler,
) {
    val buttons = menu.children.filterIsInstance<MapMenuButtonWidget>()
    if (buttons.any { it.onButtonClickHandler === click }) return
    val like = buttons.firstOrNull() ?: return
    val size = like.widgetIcon
    val button = MapMenuButtonWidget(MapView.getMapView().context)
    button.widgetIcon =
        Icon
            .Builder()
            .setImageUri(0, image)
            .setSize(size?.width ?: RADIAL_IMAGE, size?.height ?: RADIAL_IMAGE)
            .setAnchor(size?.anchorX ?: (RADIAL_IMAGE / 2), size?.anchorY ?: (RADIAL_IMAGE / 2))
            .build()
    button.widgetBackground = like.widgetBackground
    button.setButtonSize(like.buttonSpan, like.buttonWidth)
    button.setOrientation(like.orientationAngle, like.orientationRadius)
    button.layoutWeight = like.layoutWeight
    button.onButtonClickHandler = click
    menu.addChildWidget(button)
}

/** A radial button's image size in pixels when its neighbour has none. */
internal const val RADIAL_IMAGE = 64
