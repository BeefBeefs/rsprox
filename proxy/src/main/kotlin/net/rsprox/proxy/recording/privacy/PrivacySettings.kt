package net.rsprox.proxy.recording.privacy

import net.rsprox.shared.settings.NopSettingSet
import net.rsprox.shared.settings.Setting
import net.rsprox.shared.settings.SettingSet
import net.rsprox.shared.settings.SettingSetStore

/** Every setting at its default, which has recording privacy on. */
private object DefaultSettings : SettingSet by NopSettingSet {
    override fun get(setting: Setting): Boolean = setting.enabled
}

/** The active settings, or the defaults if there are none to read. */
internal fun SettingSetStore.activeOrDefaults(): SettingSet =
    try {
        getActive()
    } catch (_: NoSuchElementException) {
        DefaultSettings
    }
