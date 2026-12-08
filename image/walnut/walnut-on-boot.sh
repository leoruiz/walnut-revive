#!/system/bin/sh
# Frame OS: settings that must hold on Walnut after any data reset.
# LineageOS Trust posts an onboarding notification on every boot until it is
# opened, then warns that the GSI uses public test keys. Frame OS verifies its
# own signed system image with AVB, so both prompts are noise on a frame.
# The image drops the org.lineageos.profiles feature (its service blocked
# system_server ~0.9 s at boot), so hide the Profiles settings page that would
# crash without it.
# Frame Home is direct-boot aware, so the locked-phase Home query differs from
# the unlocked one and Android drops any saved "always" Home choice. With the
# stock launcher disabled, Frame Home is the only Home and wins without one.
sleep 60
set_lineage() {
    [ "$(content query --uri "content://lineagesettings/$1" --projection value \
        --where "name=\"$2\"" 2>/dev/null)" = "Row: 0 value=$3" ] && return
    content insert --uri "content://lineagesettings/$1" \
        --bind "name:s:$2" --bind "value:s:$3"
}
set_lineage system trust_interface_hinted 1
set_lineage secure trust_warnings 0
pm disable org.lineageos.lineageparts/.profiles.ProfilesSettings >/dev/null
pm disable com.android.launcher3 >/dev/null
