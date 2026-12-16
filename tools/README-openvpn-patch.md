# Why `app/libs/openvpn-1.0.9-pi-patched.aar` exists

## The problem

The VPN engine is ics-openvpn, consumed as the published AAR
`com.github.appstacks0:openvpn:1.0.9`. That build predates Android 12 and creates **every**
`PendingIntent` with a hardcoded flags argument of `0`:

```java
PendingIntent.getActivity(this, 0, intent, 0)   // flags = 0
```

Since API 31, the platform requires each `PendingIntent` to declare `FLAG_IMMUTABLE` or
`FLAG_MUTABLE` and throws otherwise:

```
java.lang.IllegalArgumentException: com.nourtube.app: Targeting S+ (version 31 and above)
requires that one of FLAG_IMMUTABLE or FLAG_MUTABLE be specified when creating a PendingIntent.
  at de.blinkt.openvpn.core.OpenVPNService.getGraphPendingIntent
  at de.blinkt.openvpn.core.OpenVPNService.showNotification
  at de.blinkt.openvpn.core.OpenVPNService.onStartCommand
```

`showNotification` runs from `onStartCommand`, so this fired the instant a tunnel was started —
taking the whole app down every time a server was tapped (reported on 0.20.3/0.20.4, Android 12,
HONOR VNE-N41).

**Nothing in the app can influence that argument.** It is a constant in the library's bytecode. The
only app-side alternative would be dropping `targetSdk` below 31, which would change behaviour
across the entire app to work around one library.

1.0.9 is the newest published build — checked against JitPack's version list, and the `master-*`
build is identical in this respect — so there is no upstream release to move to.

## The patch

`PatchPendingIntents.java` rewrites every
`PendingIntent.getActivity/getBroadcast/getService(Context, int, Intent, int)` call whose flags
argument is a literal, OR-ing in `FLAG_IMMUTABLE` (`0x04000000`). Immutable is correct for all of
them: they launch a fixed Activity or Service and are never used for inline replies or bubbles, which
is also what Google recommends as the default.

It refuses to write a no-op — if the library ever changes shape such that no call sites match, it
throws rather than silently shipping an unpatched AAR.

Seven sites are patched, all in `de.blinkt.openvpn.core.OpenVPNService`:
`showNotification`, `addVpnActionsToNotification` (×3), `getUserInputIntent`,
`getGraphPendingIntent`, `trigger_sso`.

## Reproducing it

```sh
# 1. ASM
for a in asm asm-tree; do
  curl -sSLO "https://repo1.maven.org/maven2/org/ow2/asm/$a/9.7/$a-9.7.jar"
done

# 2. the upstream AAR
curl -sSLO "https://jitpack.io/com/github/appstacks0/openvpn/1.0.9/openvpn-1.0.9.aar"
unzip -o openvpn-1.0.9.aar classes.jar

# 3. patch
javac -cp "asm-9.7.jar;asm-tree-9.7.jar" PatchPendingIntents.java
java  -cp "asm-9.7.jar;asm-tree-9.7.jar;." PatchPendingIntents classes.jar classes-patched.jar

# 4. rebuild the AAR with the patched classes.jar swapped in, leaving every other
#    entry (AndroidManifest, res, the 20 .so files) byte-for-byte identical
```

Verify with:

```sh
javap -p -c -classpath <extracted> de.blinkt.openvpn.core.OpenVPNService \
  | grep -B1 "PendingIntent.getActivity"
# expect: ldc_w  int 67108864   (not iconst_0)
```

## Licensing

ics-openvpn is GPLv2. This is a modified copy; the modification is described above and the tool that
produces it is in this directory, so the change is fully disclosed and reproducible.
