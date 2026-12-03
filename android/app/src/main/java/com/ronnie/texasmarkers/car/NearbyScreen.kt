@file:Suppress("DEPRECATION") // setTitle/setHeaderAction keep older Android Auto versions working

package com.ronnie.texasmarkers.car

import android.Manifest
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import com.ronnie.texasmarkers.Geo
import com.ronnie.texasmarkers.NearbyMarker
import java.util.Locale

/** The main car screen: markers near you, closest first, with Stop and Mute buttons. */
class NearbyScreen(carContext: CarContext, private val session: MarkerSession) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        if (!session.tracker.hasLocationPermission()) return permissionTemplate()

        val builder = ListTemplate.Builder()
            .setTitle(session.tracker.speakingTitle?.let { "Reading: $it" } ?: "Nearby Texas markers")
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actionStrip())

        if (!session.tracker.dataLoaded || session.tracker.lastLocation == null) {
            return builder.setLoading(true).build()
        }

        val limit = carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        val items = ItemList.Builder().setNoItemsMessage("No markers within 25 miles")
        session.tracker.nearby.take(limit).forEach { items.addItem(row(it)) }
        return builder.setSingleList(items.build()).build()
    }

    private fun row(n: NearbyMarker): Row {
        val m = n.marker
        val miles = String.format(Locale.US, "%.1f mi", Geo.metersToMiles(n.distanceM))
        val details = listOfNotNull(miles, "${m.county} County", m.year?.toString()).joinToString(" · ")
        return Row.Builder()
            .setTitle(m.title)
            .addText(details)
            .setOnClickListener { screenManager.push(MarkerScreen(carContext, session, n)) }
            .build()
    }

    private fun actionStrip(): ActionStrip {
        val strip = ActionStrip.Builder()
        if (session.tracker.isSpeaking) {
            strip.addAction(Action.Builder().setTitle("Stop").setOnClickListener { session.tracker.stopReading() }.build())
        }
        strip.addAction(
            Action.Builder()
                .setTitle(if (session.tracker.muted) "Unmute" else "Mute")
                .setOnClickListener { session.tracker.muted = !session.tracker.muted }
                .build(),
        )
        return strip.build()
    }

    private fun permissionTemplate(): Template =
        MessageTemplate.Builder("Texas Markers needs your location to find markers near you. You'll approve it on your phone.")
            .setTitle("Allow location")
            .setHeaderAction(Action.APP_ICON)
            .addAction(
                Action.Builder()
                    .setTitle("Allow")
                    .setOnClickListener(
                        ParkedOnlyOnClickListener.create {
                            carContext.requestPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION)) { granted, _ ->
                                if (granted.isNotEmpty()) session.tracker.startLocationIfAllowed()
                                invalidate()
                            }
                        },
                    )
                    .build(),
            )
            .build()
}
