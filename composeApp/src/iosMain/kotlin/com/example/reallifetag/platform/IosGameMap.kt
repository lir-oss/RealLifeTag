package com.example.reallifetag.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import com.example.reallifetag.model.LatLng
import com.example.reallifetag.model.Player
import com.example.reallifetag.model.Role
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreLocation.*
import platform.MapKit.*
import platform.UIKit.*
import platform.darwin.NSObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

class IosMapDelegate : NSObject(), MKMapViewDelegateProtocol {
    override fun mapView(mapView: MKMapView, rendererForOverlay: MKOverlayProtocol): MKOverlayRenderer {
        if (rendererForOverlay is MKCircle) {
            val renderer = MKCircleRenderer(rendererForOverlay)
            renderer.strokeColor = UIColor.redColor
            renderer.fillColor = UIColor.redColor.colorWithAlphaComponent(0.2)
            renderer.lineWidth = 3.0
            return renderer
        }
        return MKOverlayRenderer(rendererForOverlay)
    }

    override fun mapView(mapView: MKMapView, viewForAnnotation: MKAnnotationProtocol): MKAnnotationView? {
        val annotation = viewForAnnotation as? MKPointAnnotation ?: return null
        val identifier = "PlayerMarker"
        val view = (mapView.dequeueReusableAnnotationViewWithIdentifier(identifier) as? MKMarkerAnnotationView)
            ?: MKMarkerAnnotationView(annotation, reuseIdentifier = identifier)

        view.annotation = annotation
        val title = annotation.title ?: ""
        if (title.contains("(You)")) {
            view.markerTintColor = UIColor.colorWithRed(0.16, 0.71, 0.96, 1.0)
        } else if (title.contains("Teammate")) {
            view.markerTintColor = UIColor.colorWithRed(0.0, 0.9, 0.46, 1.0)
        } else {
            view.markerTintColor = UIColor.colorWithRed(1.0, 0.32, 0.32, 1.0)
        }
        return view
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun GameMap(
    modifier: Modifier,
    zoneCenter: LatLng,
    zoneRadiusMeters: Float,
    cameraTarget: LatLng,
    targetZoom: Float,
    targetBearing: Float,
    isMapLockedToHeading: Boolean,
    players: List<Player>,
    myDeviceId: String,
    myRole: Role,
    isHeadStart: Boolean,
    pingAlpha: Float,
    windowWidthDp: Float,
    windowHeightDp: Float
) {
    val delegate = remember { IosMapDelegate() }
    val isMyRoleRunner = myRole == Role.RUNNER
    val playersSnapshot = players.toList()

    // Match Google Maps Android ground span in meters for the same targetZoom and container dp size
    val latRad = cameraTarget.latitude * (PI / 180.0)
    val metersPerDp = (156543.03392 * cos(latRad)) / 2.0.pow(targetZoom.toDouble())
    val widthMeters = if (windowWidthDp > 0f) {
        (windowWidthDp.toDouble() * metersPerDp).coerceAtLeast(100.0)
    } else {
        (zoneRadiusMeters.toDouble() * 2.8).coerceAtLeast(150.0)
    }
    val heightMeters = if (windowHeightDp > 0f) {
        (windowHeightDp.toDouble() * metersPerDp).coerceAtLeast(100.0)
    } else {
        (zoneRadiusMeters.toDouble() * 2.8).coerceAtLeast(150.0)
    }

    UIKitView(
        modifier = modifier,
        factory = {
            MKMapView().apply {
                this.delegate = delegate
                zoomEnabled = false
                scrollEnabled = false
                rotateEnabled = false
                pitchEnabled = false
                showsUserLocation = false
            }
        },
        update = { mapView ->
            // Keep Camera Strictly Centered on the Middle of the Zone with Android-equivalent map span
            val centerCoord = CLLocationCoordinate2DMake(cameraTarget.latitude, cameraTarget.longitude)
            val region = MKCoordinateRegionMakeWithDistance(
                centerCoordinate = centerCoord,
                latitudinalMeters = heightMeters,
                longitudinalMeters = widthMeters
            )
            mapView.setRegion(region, animated = false)

            // Update Zone Circle Overlay
            mapView.removeOverlays(mapView.overlays)
            val zoneCoord = CLLocationCoordinate2DMake(zoneCenter.latitude, zoneCenter.longitude)
            val circle = MKCircle.circleWithCenterCoordinate(zoneCoord, zoneRadiusMeters.toDouble())
            mapView.addOverlay(circle)

            // Update Player Annotations
            mapView.removeAnnotations(mapView.annotations)
            playersSnapshot.forEach { p ->
                if (!p.isTagged) {
                    val isYou = (p.id == myDeviceId || p.id == "6")
                    val isTeammate = (p.role == myRole)
                    val showMarker = when {
                        isYou -> true
                        !isHeadStart -> true
                        isTeammate -> true
                        isMyRoleRunner && p.role == Role.HUNTER -> true
                        else -> false
                    }

                    if (showMarker) {
                        val pos = if (isYou || isTeammate || p.role == Role.HUNTER || p.isLiveExposed) p.latLng else (p.lastPingLocation ?: p.latLng)
                        val annotation = MKPointAnnotation().apply {
                            setCoordinate(CLLocationCoordinate2DMake(pos.latitude, pos.longitude))
                            setTitle(if (isYou) "${p.name} (You)" else "${p.name} (${if (isTeammate) "Teammate" else "Enemy"})")
                            setSubtitle(if (isYou) "Your Live Location" else if (isTeammate) "Teammate Location" else "Last Known Location")
                        }
                        mapView.addAnnotation(annotation)
                    }
                }
            }
        }
    )
}
