package com.ronnie.texasmarkers.car

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator

/**
 * Entry point Android Auto binds to when you open Texas Markers on the car screen.
 * Nothing in this app runs until that happens, and it all stops when the session ends.
 */
class MarkerCarAppService : CarAppService() {
    // Personal, sideloaded app: accept any Android Auto host (including the desktop test screen).
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(sessionInfo: SessionInfo): Session = MarkerSession()
}
