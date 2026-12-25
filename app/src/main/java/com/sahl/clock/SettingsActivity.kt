package com.sahl.clock

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * Sahl Clock Settings:
 * Appearance (Theme / Language / Numeral Style / 12h-24h), Alarm Defaults,
 * SahlAdhan Union integration, Permissions, Updates, and About.
 */
class SettingsActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ClockPrefs.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClockUi.edgeToEdge(this)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val isAr = ClockPrefs.isArabic(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        ClockUi.applyInsets(root)

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ClockUi.dp(this@SettingsActivity, 10), ClockUi.dp(this@SettingsActivity, 10),
                ClockUi.dp(this@SettingsActivity, 16), ClockUi.dp(this@SettingsActivity, 10))
        }
        val backBtn = ClockUi.iconButton(this, R.drawable.ic_back, getString(R.string.back), p, p.ink) {
            finish()
        }.apply {
            if (isAr) rotation = 180f
        }
        topBar.addView(backBtn)
        topBar.addView(ClockUi.label(this, getString(R.string.settings), p, 22f, bold = true).apply {
            setPadding(ClockUi.dp(this@SettingsActivity, 8), 0, 0, 0)
        }, ClockUi.lp(0, WRAP_CONTENT, 1f))
        root.addView(topBar)

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@SettingsActivity, 16), ClockUi.dp(this@SettingsActivity, 4),
                ClockUi.dp(this@SettingsActivity, 16), ClockUi.dp(this@SettingsActivity, 28))
        }

        // Section: Appearance & Language
        body.addView(sectionHeader(getString(R.string.section_appearance), p))
        val appCard = ClockUi.card(this, p, padDp = 6)

        val themeLabel = when (ClockPrefs.theme(this)) {
            "light" -> getString(R.string.theme_light)
            "system" -> getString(R.string.theme_system)
            else -> getString(R.string.theme_dark)
        }
        appCard.addView(ClockUi.sheetRow(this, p, getString(R.string.theme_title), R.drawable.ic_palette, themeLabel) {
            ClockUi.optionsSheet(this, getString(R.string.theme_title), listOf(
                ClockUi.Option(getString(R.string.theme_dark), selected = ClockPrefs.theme(this) == "dark") {
                    ClockPrefs.setTheme(this, "dark"); recreate()
                },
                ClockUi.Option(getString(R.string.theme_light), selected = ClockPrefs.theme(this) == "light") {
                    ClockPrefs.setTheme(this, "light"); recreate()
                },
                ClockUi.Option(getString(R.string.theme_system), selected = ClockPrefs.theme(this) == "system") {
                    ClockPrefs.setTheme(this, "system"); recreate()
                },
            ))
        })

        val langLabel = when (ClockPrefs.lang(this)) {
            "en" -> getString(R.string.lang_en)
            "ar" -> getString(R.string.lang_ar)
            else -> getString(R.string.lang_system)
        }
        appCard.addView(ClockUi.sheetRow(this, p, getString(R.string.language_title), R.drawable.ic_language, langLabel) {
            ClockUi.optionsSheet(this, getString(R.string.language_title), listOf(
                ClockUi.Option(getString(R.string.lang_system), selected = ClockPrefs.lang(this) == "system") {
                    ClockPrefs.setLang(this, "system"); ClockWidgetProvider.updateAll(this); recreate()
                },
                ClockUi.Option(getString(R.string.lang_en), selected = ClockPrefs.lang(this) == "en") {
                    ClockPrefs.setLang(this, "en"); ClockWidgetProvider.updateAll(this); recreate()
                },
                ClockUi.Option(getString(R.string.lang_ar), selected = ClockPrefs.lang(this) == "ar") {
                    ClockPrefs.setLang(this, "ar"); ClockWidgetProvider.updateAll(this); recreate()
                },
            ))
        })

        val numLabel = when (ClockPrefs.numerals(this)) {
            NumeralFormatter.STYLE_ARABIC -> getString(R.string.numeral_arabic)
            NumeralFormatter.STYLE_WESTERN -> getString(R.string.numeral_western)
            else -> getString(R.string.numeral_system)
        }
        appCard.addView(ClockUi.sheetRow(this, p, getString(R.string.numeral_title), R.drawable.ic_tab_world, numLabel) {
            ClockUi.optionsSheet(this, getString(R.string.numeral_title), listOf(
                ClockUi.Option(getString(R.string.numeral_system), selected = ClockPrefs.numerals(this) == NumeralFormatter.STYLE_SYSTEM) {
                    ClockPrefs.setNumerals(this, NumeralFormatter.STYLE_SYSTEM); ClockWidgetProvider.updateAll(this); render()
                },
                ClockUi.Option(getString(R.string.numeral_arabic), selected = ClockPrefs.numerals(this) == NumeralFormatter.STYLE_ARABIC) {
                    ClockPrefs.setNumerals(this, NumeralFormatter.STYLE_ARABIC); ClockWidgetProvider.updateAll(this); render()
                },
                ClockUi.Option(getString(R.string.numeral_western), selected = ClockPrefs.numerals(this) == NumeralFormatter.STYLE_WESTERN) {
                    ClockPrefs.setNumerals(this, NumeralFormatter.STYLE_WESTERN); ClockWidgetProvider.updateAll(this); render()
                },
            ))
        })

        val fmtLabel = if (ClockPrefs.is24h(this)) getString(R.string.time_format_24h) else getString(R.string.time_format_12h)
        appCard.addView(ClockUi.sheetRow(this, p, getString(R.string.time_format_title), R.drawable.ic_tab_alarm, fmtLabel) {
            ClockUi.optionsSheet(this, getString(R.string.time_format_title), listOf(
                ClockUi.Option(getString(R.string.time_format_12h), selected = !ClockPrefs.is24h(this)) {
                    ClockPrefs.set24h(this, false); ClockWidgetProvider.updateAll(this); render()
                },
                ClockUi.Option(getString(R.string.time_format_24h), selected = ClockPrefs.is24h(this)) {
                    ClockPrefs.set24h(this, true); ClockWidgetProvider.updateAll(this); render()
                },
            ))
        })
        body.addView(appCard)

        // Section: Alarm defaults
        body.addView(sectionHeader(getString(R.string.section_alarm_defaults), p))
        val defCard = ClockUi.card(this, p, padDp = 6)

        val snoozeStr = getString(R.string.minutes_label, NumeralFormatter.formatDigits(ClockPrefs.defaultSnooze(this).toString(), arabic))
        defCard.addView(ClockUi.sheetRow(this, p, getString(R.string.default_snooze_title), R.drawable.ic_snooze, snoozeStr) {
            ClockUi.optionsSheet(this, getString(R.string.default_snooze_title), listOf(5, 10, 15).map { m ->
                ClockUi.Option(
                    getString(R.string.minutes_label, NumeralFormatter.formatDigits(m.toString(), arabic)),
                    selected = ClockPrefs.defaultSnooze(this) == m,
                ) {
                    ClockPrefs.setDefaultSnooze(this, m); render()
                }
            })
        })

        // Custom fade-in slider row
        val fadeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 8),
                ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 8))
        }
        val fadeValueTv = ClockUi.label(
            this,
            getString(R.string.alarm_fade_sec, NumeralFormatter.formatDigits(ClockPrefs.defaultFade(this).toString(), arabic)),
            p, 13f, bold = true, color = p.emerald,
        )
        val fadeHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ClockUi.icon(this@SettingsActivity, R.drawable.ic_fade, p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@SettingsActivity, 14)
            })
            addView(ClockUi.label(this@SettingsActivity, getString(R.string.default_fade_title), p, 15f), ClockUi.lp(0, WRAP_CONTENT, 1f))
            addView(fadeValueTv)
        }
        val fadeSlider = ClockUi.SahlSlider(this, p, 0, 120, ClockPrefs.defaultFade(this)) { v ->
            ClockPrefs.setDefaultFade(this, v)
            fadeValueTv.text = getString(R.string.alarm_fade_sec, NumeralFormatter.formatDigits(v.toString(), arabic))
        }
        fadeCol.addView(fadeHeader)
        fadeCol.addView(fadeSlider, ClockUi.lp(top = ClockUi.dp(this, 6)))
        defCard.addView(fadeCol)

        val vibRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ClockUi.dp(this@SettingsActivity, 50)
            setPadding(ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6),
                ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6))
            addView(ClockUi.icon(this@SettingsActivity, R.drawable.ic_vibrate, p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@SettingsActivity, 14)
            })
            addView(ClockUi.label(this@SettingsActivity, getString(R.string.default_vibrate_title), p, 15f), ClockUi.lp(0, WRAP_CONTENT, 1f))
            addView(ClockUi.SahlToggle(this@SettingsActivity, p, ClockPrefs.defaultVibrate(this@SettingsActivity)) { on ->
                ClockPrefs.setDefaultVibrate(this@SettingsActivity, on)
            })
        }
        defCard.addView(vibRow)

        // Default ringtone picker row
        val curRingStr = ClockPrefs.defaultRingtone(this)
        val curRingName = if (curRingStr.isBlank()) {
            getString(R.string.ringtone_default)
        } else {
            runCatching { RingtoneManager.getRingtone(this, Uri.parse(curRingStr))?.getTitle(this) }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: getString(R.string.ringtone_default)
        }
        defCard.addView(ClockUi.sheetRow(this, p, getString(R.string.default_ringtone_title), R.drawable.ic_bell, curRingName) {
            val existingUri = if (curRingStr.isNotBlank()) runCatching { Uri.parse(curRingStr) }.getOrNull() else null
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.ringtone_pick_title))
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
            }
            @Suppress("DEPRECATION")
            runCatching { startActivityForResult(intent, RC_PICK_RINGTONE) }
        })

        // Flip phone to snooze toggle
        val flipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ClockUi.dp(this@SettingsActivity, 50)
            setPadding(ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6),
                ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6))
            addView(ClockUi.icon(this@SettingsActivity, R.drawable.ic_snooze, p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@SettingsActivity, 14)
            })
            addView(ClockUi.label(this@SettingsActivity, getString(R.string.flip_snooze_title), p, 15f), ClockUi.lp(0, WRAP_CONTENT, 1f))
            addView(ClockUi.SahlToggle(this@SettingsActivity, p, ClockPrefs.flipToSnooze(this@SettingsActivity)) { on ->
                ClockPrefs.setFlipToSnooze(this@SettingsActivity, on)
            })
        }
        defCard.addView(flipRow)

        // Volume-down to snooze toggle
        val volRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ClockUi.dp(this@SettingsActivity, 50)
            setPadding(ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6),
                ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6))
            addView(ClockUi.icon(this@SettingsActivity, R.drawable.ic_fade, p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@SettingsActivity, 14)
            })
            addView(ClockUi.label(this@SettingsActivity, getString(R.string.volume_snooze_title), p, 15f), ClockUi.lp(0, WRAP_CONTENT, 1f))
            addView(ClockUi.SahlToggle(this@SettingsActivity, p, ClockPrefs.volumeToSnooze(this@SettingsActivity)) { on ->
                ClockPrefs.setVolumeToSnooze(this@SettingsActivity, on)
            })
        }
        defCard.addView(volRow)
        body.addView(defCard)

        // Section: Sahl Union & Permissions
        body.addView(sectionHeader(getString(R.string.section_integrations), p))
        val intCard = ClockUi.card(this, p, padDp = 6)

        val connected = ClockPrefs.cachedFajrFromUnion(this)
        val installed = AdhanUnionClient.isInstalled(this)
        val adhanStatus = if (connected) getString(R.string.prayer_connected) else getString(R.string.prayer_standalone)
        intCard.addView(ClockUi.sheetRow(this, p, getString(R.string.adhan_link_title), R.drawable.ic_mosque, adhanStatus) {
            if (installed) AdhanUnionClient.openSahlAdhan(this)
        })

        val notifOk = getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
        intCard.addView(ClockUi.sheetRow(
            this, p, getString(R.string.perm_notifications), R.drawable.ic_bell,
            if (notifOk) getString(R.string.perm_ready) else getString(R.string.perm_setup),
        ) {
            runCatching {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        })

        val exactOk = AlarmScheduler.canScheduleExact(this)
        intCard.addView(ClockUi.sheetRow(
            this, p, getString(R.string.perm_exact_alarms), R.drawable.ic_tab_alarm,
            if (exactOk) getString(R.string.perm_ready) else getString(R.string.perm_setup),
        ) {
            if (Build.VERSION.SDK_INT >= 31) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                }
            }
        })
        body.addView(intCard)

        // Section: Updates
        body.addView(sectionHeader(getString(R.string.section_updates), p))
        val updCard = ClockUi.card(this, p, padDp = 6)
        val versionStr = getString(R.string.update_version, NumeralFormatter.formatDigits(BuildConfig.VERSION_NAME, arabic))
        updCard.addView(ClockUi.sheetRow(this, p, getString(R.string.update_check), R.drawable.ic_update, versionStr) {
            Toast.makeText(this, getString(R.string.update_checking), Toast.LENGTH_SHORT).show()
            Updater.check(this, manual = true) { result ->
                result.onSuccess { rel ->
                    if (rel == null) {
                        ClockUi.dialog(this, getString(R.string.update_check), getString(R.string.update_current))
                    } else {
                        ClockUi.dialog(
                            this,
                            getString(R.string.update_available, rel.tag),
                            rel.notes.ifBlank { versionStr },
                            actions = listOf(
                                ClockUi.Action(getString(R.string.close)),
                                ClockUi.Action(getString(R.string.update_open_release), primary = true) {
                                    Updater.openRelease(this, rel)
                                },
                            ),
                        )
                    }
                }.onFailure {
                    ClockUi.dialog(this, getString(R.string.update_check), getString(R.string.update_error))
                }
            }
        })

        val autoUpdRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ClockUi.dp(this@SettingsActivity, 50)
            setPadding(ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6),
                ClockUi.dp(this@SettingsActivity, 12), ClockUi.dp(this@SettingsActivity, 6))
            addView(ClockUi.icon(this@SettingsActivity, R.drawable.ic_check, p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@SettingsActivity, 14)
            })
            addView(ClockUi.label(this@SettingsActivity, getString(R.string.update_auto), p, 15f), ClockUi.lp(0, WRAP_CONTENT, 1f))
            addView(ClockUi.SahlToggle(this@SettingsActivity, p, ClockPrefs.autoUpdate(this@SettingsActivity)) { on ->
                ClockPrefs.setAutoUpdate(this@SettingsActivity, on)
            })
        }
        updCard.addView(autoUpdRow)
        body.addView(updCard)

        // About
        body.addView(sectionHeader(getString(R.string.about_title), p))
        val aboutCard = ClockUi.card(this, p, padDp = 16)
        aboutCard.addView(ClockUi.label(this, "${getString(R.string.app_name)} · v${BuildConfig.VERSION_NAME}", p, 15.5f, bold = true, color = p.ink))
        aboutCard.addView(ClockUi.label(this, getString(R.string.about_desc), p, 13.5f, color = p.muted), ClockUi.lp(top = ClockUi.dp(this, 6)))
        body.addView(aboutCard)

        scroll.addView(body)
        root.addView(scroll, ClockUi.lp(MATCH_PARENT, 0, 1f))

        setContentView(root)
        ClockUi.applySystemBarAppearance(this, p)
        ClockUi.applyFont(root)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_PICK_RINGTONE && resultCode == RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            ClockPrefs.setDefaultRingtone(this, uri?.toString().orEmpty())
            render()
        }
    }

    private fun sectionHeader(text: String, p: ClockUi.Palette) =
        ClockUi.label(this, text, p, 12.5f, bold = true, color = p.emerald).apply {
            setPadding(ClockUi.dp(this@SettingsActivity, 6), ClockUi.dp(this@SettingsActivity, 16),
                ClockUi.dp(this@SettingsActivity, 6), ClockUi.dp(this@SettingsActivity, 8))
        }

    companion object {
        private const val RC_PICK_RINGTONE = 701
    }
}
