@file:Suppress("DEPRECATION") // setTitle/setHeaderAction keep older Android Auto versions working

package com.ronnie.texasmarkers.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import com.ronnie.texasmarkers.Geo
import com.ronnie.texasmarkers.NearbyMarker
import java.util.Locale

/** One marker: a short preview and a button to hear it (again). */
class MarkerScreen(
    carContext: CarContext,
    private val session: MarkerSession,
    private val item: NearbyMarker,
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val m = item.marker
        val miles = String.format(Locale.US, "%.1f miles away", Geo.metersToMiles(item.distanceM))
        val preview = if (m.speechText.length > 160) m.speechText.take(157).trimEnd() + "…" else m.speechText

        val pane = Pane.Builder()
            .addRow(Row.Builder().setTitle(listOfNotNull("${m.county} County", m.year?.toString()).joinToString(" · ")).addText(miles).build())
            .addRow(Row.Builder().setTitle(preview).build())
            .addAction(
                Action.Builder()
                    .setTitle("Read aloud")
                    .setFlags(Action.FLAG_PRIMARY)
                    .setOnClickListener { session.tracker.readNow(item); invalidate() }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setTitle("Stop")
                    .setOnClickListener { session.tracker.stopReading(); invalidate() }
                    .build(),
            )
            .build()

        return PaneTemplate.Builder(pane)
            .setTitle(m.title)
            .setHeaderAction(Action.BACK)
            .build()
    }
}
