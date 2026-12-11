package com.example.mapconductorprc.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FlutterMapBridgeTest {

    private val tokyoStation = BridgeMarker(
        id = "tokyo-station",
        latitude = 35.6812,
        longitude = 139.7671,
        title = "東京駅",
    )
    private val kandaStation = BridgeMarker(
        id = "kanda-station",
        latitude = 35.6918,
        longitude = 139.7709,
    )

    @Test
    fun moveCameraCommandRoundTripsThroughMethodChannelMap() {
        val command = BridgeCommand.MoveCamera(
            BridgeMoveCamera(
                latitude = 35.6918,
                longitude = 139.7709,
                zoom = 15.5,
                bearing = 45.0,
                tilt = 30.0,
                durationMillis = 800L,
            ),
        )

        val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
            FlutterMapBridgeProtocol.METHOD_MOVE_CAMERA,
            FlutterMapBridgeProtocol.commandToMethodChannelArgs(command),
        )

        assertEquals(command, parsed)
    }

    @Test
    fun moveCameraAcceptsDartIntValuesFromStandardMessageCodec() {
        // Dart の int はコーデックで Integer / Long になるため Number として読む。
        val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
            "moveCamera",
            mapOf(
                "latitude" to 35.6918,
                "longitude" to 139,
                "zoom" to 14,
                "durationMillis" to 800,
            ),
        )

        assertEquals(
            BridgeCommand.MoveCamera(
                BridgeMoveCamera(
                    latitude = 35.6918,
                    longitude = 139.0,
                    zoom = 14.0,
                    durationMillis = 800L,
                ),
            ),
            parsed,
        )
    }

    @Test
    fun moveCameraWithOnlyPositionLeavesOptionalFieldsNull() {
        val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
            "moveCamera",
            mapOf("latitude" to 35.0, "longitude" to 139.0),
        ) as BridgeCommand.MoveCamera

        assertNull(parsed.move.zoom)
        assertNull(parsed.move.bearing)
        assertNull(parsed.move.tilt)
        assertNull(parsed.move.durationMillis)
    }

    @Test
    fun setMarkersCommandRoundTripsThroughMethodChannelMap() {
        val command = BridgeCommand.SetMarkers(listOf(tokyoStation, kandaStation))

        val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
            FlutterMapBridgeProtocol.METHOD_SET_MARKERS,
            FlutterMapBridgeProtocol.commandToMethodChannelArgs(command),
        )

        assertEquals(command, parsed)
    }

    @Test
    fun switchProviderRoundTripsBothProviders() {
        BridgeProvider.entries.forEach { provider ->
            val command = BridgeCommand.SwitchProvider(provider)

            val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
                FlutterMapBridgeProtocol.METHOD_SWITCH_PROVIDER,
                FlutterMapBridgeProtocol.commandToMethodChannelArgs(command),
            )

            assertEquals(command, parsed)
        }
    }

    @Test
    fun markerClickAndCameraIdleEventsRoundTripThroughMethodChannelMap() {
        val markerClick = BridgeEvent.MarkerClick(
            markerId = "tokyo-station",
            latitude = 35.6812,
            longitude = 139.7671,
        )
        val (markerMethod, markerArgs) =
            FlutterMapBridgeProtocol.eventToMethodChannel(markerClick)
        assertEquals("onMarkerClick", markerMethod)
        assertEquals(
            markerClick,
            FlutterMapBridgeProtocol.eventFromMethodChannel(markerMethod, markerArgs),
        )

        val cameraIdle = BridgeEvent.CameraIdle(
            BridgeCameraPosition(
                latitude = 35.6984,
                longitude = 139.7731,
                zoom = 16.0,
                bearing = 90.0,
                tilt = 45.0,
            ),
        )
        val (cameraMethod, cameraArgs) =
            FlutterMapBridgeProtocol.eventToMethodChannel(cameraIdle)
        assertEquals("onCameraIdle", cameraMethod)
        assertEquals(
            cameraIdle,
            FlutterMapBridgeProtocol.eventFromMethodChannel(cameraMethod, cameraArgs),
        )
    }

    @Test
    fun commandsRoundTripThroughJsonEnvelope() {
        val commands = listOf(
            BridgeCommand.MoveCamera(
                BridgeMoveCamera(
                    latitude = 35.6812,
                    longitude = 139.7671,
                    zoom = 14.25,
                    durationMillis = 650L,
                ),
            ),
            BridgeCommand.SetMarkers(listOf(tokyoStation, kandaStation)),
            BridgeCommand.SwitchProvider(BridgeProvider.OPEN_MOBILE_MAPS),
        )

        commands.forEach { command ->
            val json = FlutterMapBridgeProtocol.commandToJson(command)
            assertEquals(command, FlutterMapBridgeProtocol.commandFromJson(json))
        }
    }

    @Test
    fun jsonEscapesQuotesNewlinesAndKeepsJapaneseTitle() {
        val marker = BridgeMarker(
            id = "quoted",
            latitude = 35.0,
            longitude = 139.0,
            title = "引用符\"と改行\nと日本語「東京」",
        )
        val command = BridgeCommand.SetMarkers(listOf(marker))

        val json = FlutterMapBridgeProtocol.commandToJson(command)

        assertEquals(command, FlutterMapBridgeProtocol.commandFromJson(json))
        assertFalse(json.contains("\n"))
    }

    @Test
    fun eventsRoundTripThroughJsonEnvelope() {
        val event = BridgeEvent.CameraIdle(
            BridgeCameraPosition(
                latitude = 35.6812,
                longitude = 139.7671,
                zoom = 13.5,
            ),
        )

        val json = FlutterMapBridgeProtocol.eventToJson(event)

        assertEquals(event, FlutterMapBridgeProtocol.eventFromJson(json))
        assertTrue(json.startsWith("{\"method\":\"onCameraIdle\""))
    }

    @Test
    fun malformedJsonIsRejected() {
        assertProtocolError { FlutterMapBridgeProtocol.commandFromJson("{\"method\":") }
        assertProtocolError { FlutterMapBridgeProtocol.commandFromJson("not json") }
        assertProtocolError { FlutterMapBridgeProtocol.commandFromJson("{} trailing") }
        assertProtocolError { FlutterMapBridgeProtocol.commandFromJson("[]") }
    }

    @Test
    fun unknownMethodAndProviderAreRejected() {
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel("flyTo", emptyMap<String, Any?>())
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "switchProvider",
                mapOf("provider" to "googleMaps"),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.eventFromMethodChannel("onMapClick", emptyMap<String, Any?>())
        }
    }

    @Test
    fun missingRequiredFieldsAreRejected() {
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to 35.0),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel("moveCamera", null)
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "setMarkers",
                mapOf("markers" to listOf(mapOf("latitude" to 35.0, "longitude" to 139.0))),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel("setMarkers", emptyMap<String, Any?>())
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel("switchProvider", emptyMap<String, Any?>())
        }
    }

    @Test
    fun invalidCoordinatesAndZoomAreRejected() {
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to 91.0, "longitude" to 139.0),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to 35.0, "longitude" to -181.0),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to 35.0, "longitude" to 139.0, "zoom" to 23.0),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to 35.0, "longitude" to 139.0, "durationMillis" to -1),
            )
        }
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "setMarkers",
                mapOf(
                    "markers" to listOf(
                        mapOf("id" to "  ", "latitude" to 35.0, "longitude" to 139.0),
                    ),
                ),
            )
        }
        // 文字列の数字はコーデック経由では来ないため拒否する。
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "moveCamera",
                mapOf("latitude" to "35.0", "longitude" to 139.0),
            )
        }
    }

    @Test
    fun markersRejectNonStringTitle() {
        assertProtocolError {
            FlutterMapBridgeProtocol.commandFromMethodChannel(
                "setMarkers",
                mapOf(
                    "markers" to listOf(
                        mapOf("id" to "a", "latitude" to 35.0, "longitude" to 139.0, "title" to 42),
                    ),
                ),
            )
        }
    }

    @Test
    fun initialSnapshotUsesDefaultTokyoCameraAndMapLibre() {
        val bridge = FlutterMapBridge()

        val snapshot = bridge.snapshot()

        assertEquals(BridgeProvider.MAPLIBRE, snapshot.provider)
        assertEquals(FlutterMapBridge.DEFAULT_CAMERA, snapshot.camera)
        assertTrue(snapshot.markers.isEmpty())
        assertNull(snapshot.selectedMarkerId)
        assertTrue(bridge.drainEvents().isEmpty())
    }

    @Test
    fun moveCameraCommandUpdatesPositionAndKeepsOmittedZoom() {
        val bridge = FlutterMapBridge()

        bridge.handleCommand(
            BridgeCommand.MoveCamera(
                BridgeMoveCamera(latitude = 35.6918, longitude = 139.7709),
            ),
        )

        assertEquals(35.6918, bridge.camera.latitude, 0.0)
        assertEquals(139.7709, bridge.camera.longitude, 0.0)
        assertEquals(13.5, bridge.camera.zoom, 0.0)
    }

    @Test
    fun setMarkersReplacesAllAndClearsStaleSelection() {
        val bridge = FlutterMapBridge()
        bridge.applySetMarkers(listOf(tokyoStation, kandaStation))
        bridge.notifyMarkerClicked(tokyoStation.id)
        bridge.drainEvents()

        bridge.applySetMarkers(listOf(kandaStation))

        assertEquals(listOf(kandaStation), bridge.markers)
        assertNull(bridge.selectedMarkerId)
    }

    @Test
    fun duplicateMarkerIdsKeepLastOccurrence() {
        val bridge = FlutterMapBridge()
        val movedTokyo = tokyoStation.copy(latitude = 35.7, title = "移動後")

        bridge.applySetMarkers(listOf(tokyoStation, kandaStation, movedTokyo))

        assertEquals(listOf(movedTokyo, kandaStation), bridge.markers)
    }

    @Test
    fun switchProviderPreservesCameraAndMarkers() {
        val bridge = FlutterMapBridge()
        bridge.applySetMarkers(listOf(tokyoStation))
        bridge.applyMoveCamera(BridgeMoveCamera(latitude = 35.6984, longitude = 139.7731, zoom = 16.0))

        bridge.applySwitchProvider(BridgeProvider.OPEN_MOBILE_MAPS)
        bridge.applySwitchProvider(BridgeProvider.OPEN_MOBILE_MAPS)

        assertEquals(BridgeProvider.OPEN_MOBILE_MAPS, bridge.provider)
        assertEquals(35.6984, bridge.camera.latitude, 0.0)
        assertEquals(139.7731, bridge.camera.longitude, 0.0)
        assertEquals(listOf(tokyoStation), bridge.markers)
    }

    @Test
    fun markerClickQueuesEventOnlyForKnownMarker() {
        val bridge = FlutterMapBridge()
        bridge.applySetMarkers(listOf(tokyoStation))

        assertTrue(bridge.notifyMarkerClicked(tokyoStation.id))
        assertEquals(tokyoStation.id, bridge.selectedMarkerId)
        assertEquals(
            listOf(
                BridgeEvent.MarkerClick(
                    markerId = tokyoStation.id,
                    latitude = tokyoStation.latitude,
                    longitude = tokyoStation.longitude,
                ),
            ),
            bridge.drainEvents(),
        )

        assertFalse(bridge.notifyMarkerClicked("no-such-marker"))
        assertEquals(tokyoStation.id, bridge.selectedMarkerId)
        assertTrue(bridge.drainEvents().isEmpty())
    }

    @Test
    fun cameraIdleUpdatesCameraQueuesEventAndDrainsOnce() {
        val bridge = FlutterMapBridge()
        val idleCamera = BridgeCameraPosition(
            latitude = 35.6717,
            longitude = 139.7650,
            zoom = 15.0,
        )

        bridge.notifyCameraIdle(idleCamera)

        assertEquals(idleCamera, bridge.camera)
        assertEquals(listOf(BridgeEvent.CameraIdle(idleCamera)), bridge.drainEvents())
        assertTrue(bridge.drainEvents().isEmpty())
    }

    @Test
    fun pendingEventQueueDropsOldestWhenConsumerStalls() {
        val bridge = FlutterMapBridge()
        val total = BRIDGE_MAX_PENDING_EVENTS + 5

        repeat(total) { index ->
            bridge.notifyCameraIdle(
                BridgeCameraPosition(
                    latitude = (index % 80).toDouble(),
                    longitude = 139.0,
                    zoom = 10.0,
                ),
            )
        }

        val events = bridge.drainEvents()
        assertEquals(BRIDGE_MAX_PENDING_EVENTS, events.size)
        val first = events.first() as BridgeEvent.CameraIdle
        assertEquals((total - BRIDGE_MAX_PENDING_EVENTS).toDouble(), first.camera.latitude, 0.0)
        assertTrue(bridge.drainEvents().isEmpty())
    }

    @Test
    fun handleMethodCallAppliesCommandAndReturnsSnapshotMap() {
        val bridge = FlutterMapBridge()

        val result = bridge.handleMethodCall(
            "switchProvider",
            mapOf("provider" to "openMobileMaps"),
        )

        assertEquals("openMobileMaps", result["provider"])
        assertEquals(35.6812, result["latitude"])
        assertEquals(0, result["markerCount"])
        assertEquals(BridgeProvider.OPEN_MOBILE_MAPS, bridge.provider)
    }

    @Test
    fun fullDartToAndroidSequenceKeepsStateAndEventOrder() {
        val bridge = FlutterMapBridge()

        bridge.handleMethodCall(
            "setMarkers",
            FlutterMapBridgeProtocol.commandToMethodChannelArgs(
                BridgeCommand.SetMarkers(listOf(tokyoStation, kandaStation)),
            ),
        )
        bridge.handleMethodCall(
            "moveCamera",
            mapOf("latitude" to 35.6918, "longitude" to 139.7709, "zoom" to 15.0),
        )
        bridge.notifyMarkerClicked(kandaStation.id)
        bridge.notifyCameraIdle(
            BridgeCameraPosition(latitude = 35.6918, longitude = 139.7709, zoom = 15.0),
        )
        bridge.handleMethodCall("switchProvider", mapOf("provider" to "openMobileMaps"))

        val snapshot = bridge.snapshot()
        assertEquals(BridgeProvider.OPEN_MOBILE_MAPS, snapshot.provider)
        assertEquals(2, snapshot.markers.size)
        assertEquals(kandaStation.id, snapshot.selectedMarkerId)
        assertEquals(15.0, snapshot.camera.zoom, 0.0)

        val events = bridge.drainEvents()
        assertEquals(2, events.size)
        assertTrue(events[0] is BridgeEvent.MarkerClick)
        assertTrue(events[1] is BridgeEvent.CameraIdle)
    }

    private fun assertProtocolError(block: () -> Unit) {
        try {
            block()
            fail("Expected BridgeProtocolException")
        } catch (expected: BridgeProtocolException) {
            // 拒否されることが期待どおりの動作。
        }
    }
}
