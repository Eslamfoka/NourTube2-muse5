import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Patches ics-openvpn's OpenVPNService so it can create PendingIntents on Android 12+.
 *
 * The bundled library (com.github.appstacks0:openvpn:1.0.9) predates Android 12's requirement that
 * every PendingIntent declare FLAG_IMMUTABLE or FLAG_MUTABLE. It calls
 *
 *     PendingIntent.getActivity(ctx, 0, intent, 0)
 *
 * with a hardcoded flags argument of 0, so on API 31+ the platform throws IllegalArgumentException
 * the moment the VPN service posts its notification — which happens in onStartCommand, i.e. the
 * instant a tunnel is started. It takes the whole app down with it.
 *
 * Nothing in the app can influence that argument, so the fix is to rewrite it: every
 * PendingIntent.getActivity/getBroadcast/getService call whose flags argument is a literal 0 gets
 * FLAG_IMMUTABLE (0x04000000) instead. Immutable is correct here — none of these intents are used
 * for inline replies or bubbles, they just launch a fixed Activity/Service — and it's what Google
 * recommends as the default.
 *
 * Run against the AAR's classes.jar; writes a patched copy and reports every site it changed.
 */
public final class PatchPendingIntents {

    private static final int FLAG_IMMUTABLE = 0x04000000; // 67108864
    private static final String PENDING_INTENT = "android/app/PendingIntent";
    private static final String FACTORY_DESC =
            "(Landroid/content/Context;ILandroid/content/Intent;I)Landroid/app/PendingIntent;";

    public static void main(String[] args) throws Exception {
        Path in = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        int[] patched = {0};
        int[] alreadyOk = {0};

        try (var zin = new java.util.zip.ZipInputStream(new BufferedInputStream(Files.newInputStream(in)));
             var zout = new java.util.zip.ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(out)))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                byte[] bytes = zin.readAllBytes();
                if (entry.getName().endsWith(".class")) {
                    byte[] rewritten = patchClass(bytes, entry.getName(), patched, alreadyOk);
                    if (rewritten != null) bytes = rewritten;
                }
                // Fresh entry: the original's compressed sizes no longer apply once content changed.
                zout.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                zout.write(bytes);
                zout.closeEntry();
            }
        }
        System.out.println("Patched call sites: " + patched[0]);
        System.out.println("Already had a mutability flag: " + alreadyOk[0]);
        if (patched[0] == 0) {
            throw new IllegalStateException("No call sites patched — the library shape changed; refusing to ship a no-op patch.");
        }
    }

    private static byte[] patchClass(byte[] bytes, String name, int[] patched, int[] alreadyOk) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, 0);
        boolean changed = false;

        for (MethodNode mn : cn.methods) {
            for (AbstractInsnNode insn : mn.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (call.getOpcode() != Opcodes.INVOKESTATIC) continue;
                if (!PENDING_INTENT.equals(call.owner)) continue;
                if (!FACTORY_DESC.equals(call.desc)) continue;
                if (!call.name.equals("getActivity") && !call.name.equals("getBroadcast")
                        && !call.name.equals("getService")) {
                    continue;
                }

                // The flags argument is the last one pushed, so it's the instruction immediately
                // before the call. Only a literal constant is safe to rewrite — anything computed
                // is left alone and reported, rather than guessed at.
                AbstractInsnNode flagsPush = call.getPrevious();
                Integer literal = intLiteral(flagsPush);
                if (literal == null) {
                    System.out.println("  ! " + cn.name + "." + mn.name + ": flags not a literal ("
                            + (flagsPush == null ? "none" : flagsPush.getClass().getSimpleName())
                            + ") — left unchanged, verify by hand");
                    continue;
                }
                if ((literal & 0x04000000) != 0 || (literal & 0x02000000) != 0) {
                    alreadyOk[0]++;
                    continue;
                }
                mn.instructions.set(flagsPush, new LdcInsnNode(literal | FLAG_IMMUTABLE));
                System.out.println("  + " + cn.name + "." + mn.name + " (" + call.name + "): flags "
                        + literal + " -> " + (literal | FLAG_IMMUTABLE) + " (FLAG_IMMUTABLE)");
                patched[0]++;
                changed = true;
            }
        }
        if (!changed) return null;
        // COMPUTE_MAXS: replacing ICONST_0 with LDC keeps stack depth identical, but recomputing
        // costs nothing and protects against a wider constant needing a different slot.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** The int value a constant-push instruction produces, or null if it isn't one. */
    private static Integer intLiteral(AbstractInsnNode insn) {
        if (insn == null) return null;
        int op = insn.getOpcode();
        if (op >= Opcodes.ICONST_0 && op <= Opcodes.ICONST_5) return op - Opcodes.ICONST_0;
        if (op == Opcodes.ICONST_M1) return -1;
        if (insn instanceof IntInsnNode i && (op == Opcodes.BIPUSH || op == Opcodes.SIPUSH)) return i.operand;
        if (insn instanceof LdcInsnNode l && l.cst instanceof Integer i) return i;
        return null;
    }
}
