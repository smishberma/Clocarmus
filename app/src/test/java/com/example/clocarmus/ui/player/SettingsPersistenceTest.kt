package com.example.clocarmus.ui.player

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class SettingsPersistenceTest {
    private fun preferences(
        commitResult: Boolean,
        calls: MutableList<String>,
        values: MutableMap<String, Any> = mutableMapOf()
    ): SharedPreferences {
        val pending = mutableMapOf<String, Any>()
        val editor = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            calls += method.name
            when {
                method.name == "commit" -> commitResult.also { if (it) values.putAll(pending) }
                method.name.startsWith("put") -> {
                    pending[args[0] as String] = args[1]
                    proxy
                }
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "edit" -> editor
                "getString", "getStringSet", "getBoolean" -> values[args[0]] ?: args[1]
                else -> error("Unexpected preferences call: ${method.name}")
            }
        } as SharedPreferences
    }
    @Test fun settingsReportDiskFailureInsteadOfClaimingSuccess() {
        val calls = mutableListOf<String>()
        try {
            savePlayerSettings(preferences(false, calls), PlayerSettings())
            fail("Disk failure must be reported")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Could not save settings"))
        }
        assertEquals("commit", calls.last())
        assertFalse(calls.contains("apply"))
    }
    @Test fun settingsWaitForDurableWrite() {
        val calls = mutableListOf<String>()
        savePlayerSettings(preferences(true, calls), PlayerSettings(openAfterBoot = true))
        assertEquals("commit", calls.last())
        assertFalse(calls.contains("apply"))
    }

    @Test fun hidePlayerYearDefaultsOffAndPersistsBothChoices() {
        val prefs = preferences(true, mutableListOf(), mutableMapOf("statusBar" to true))
        val existing = loadPlayerSettings(prefs)
        assertFalse(PlayerSettings().hidePlayerYear)
        assertFalse(existing.hidePlayerYear)
        assertTrue(existing.statusBar)

        val hidden = existing.copy(hidePlayerYear = true)
        savePlayerSettings(prefs, hidden)
        assertEquals(hidden, loadPlayerSettings(prefs))

        savePlayerSettings(prefs, existing)
        assertEquals(existing, loadPlayerSettings(prefs))
    }

    @Test fun inactivityDimmingDefaultsOffAndPersistsIndependentlyOfButtonFading() {
        val prefs = preferences(true, mutableListOf(), mutableMapOf("disableFade" to true))
        val existing = loadPlayerSettings(prefs)
        assertFalse(PlayerSettings().inactivityScreenDimming)
        assertFalse(existing.inactivityScreenDimming)
        assertTrue(existing.disableFade)

        for (dimming in listOf(true, false)) {
            for (disableFade in listOf(true, false)) {
                val settings = existing.copy(inactivityScreenDimming = dimming, disableFade = disableFade)
                savePlayerSettings(prefs, settings)
                assertEquals(settings, loadPlayerSettings(prefs))
            }
        }
    }

    @Test fun legacyClocksRemainDigitalAndRoundTripThroughAnalogSelection() {
        for (style in ClockStyle.entries) {
            val prefs = preferences(true, mutableListOf(),
                mutableMapOf("clock" to style.name, "twentyFourHour" to true))
            val digital = loadPlayerSettings(prefs)
            assertEquals(ClockType.DIGITAL, digital.clockType)
            assertEquals(style, digital.clock)
            assertTrue(digital.twentyFourHour)
            val analog = digital.copy(clockType = ClockType.ANALOG)
            savePlayerSettings(prefs, analog)
            val restored = loadPlayerSettings(prefs)
            assertEquals(analog, restored)
            assertEquals(AnalogClockStyle.CLASSIC, restored.analogClock)
            assertEquals(digital, restored.copy(clockType = ClockType.DIGITAL))
        }
    }

    @Test fun resetClockRestoresDefaultsAndPreservesOtherAppearance() {
        val original = PlayerSettings(clock = ClockStyle.VERTICAL, twentyFourHour = true,
            clockType = ClockType.ANALOG, analogClock = AnalogClockStyle.CLEAR_MINIMAL, rightHandDrive = true)
            .selectBackground(PlayerBackground.COFFEE)
            .selectStaticDivider(DividerStyle.BEAM)
        assertEquals(original.copy(clockType = ClockType.DIGITAL, clock = ClockStyle.DEFAULT,
            twentyFourHour = false, analogClock = AnalogClockStyle.CLASSIC), original.resetClock())
    }

    @Test fun analogStyleSelectionPersistsAcrossClockTypeChanges() {
        for (style in AnalogClockStyle.entries) {
            val prefs = preferences(true, mutableListOf())
            val analog = PlayerSettings(clockType = ClockType.ANALOG, analogClock = style)
            savePlayerSettings(prefs, analog)
            assertEquals(analog, loadPlayerSettings(prefs))

            val digital = loadPlayerSettings(prefs).copy(clockType = ClockType.DIGITAL)
            savePlayerSettings(prefs, digital)
            assertEquals(analog, loadPlayerSettings(prefs).copy(clockType = ClockType.ANALOG))
        }
    }
}
