#!/usr/bin/env python3
"""Apply only Minecraft/Fabric 26.1 API adaptations to a fresh 26.3 Twinly source tree."""
from pathlib import Path
import re
import sys

if len(sys.argv) != 2:
    raise SystemExit("Usage: port261.py <fresh copy of Twinly 26.3 sources>")
base = Path(sys.argv[1]).resolve(strict=True)
if base == Path(__file__).resolve().parents[2] or (base / ".git").exists() or (base / "tools/prepare_port.py").exists():
    raise SystemExit("Run tools/prepare_port.py 26.1, not this file on your checkout.")
if not (base / "src/main/java/dev/twinly/TwinlyClient.java").is_file():
    raise SystemExit("Expected a Twinly source directory")
if "minecraft_version=26.3" not in (base / "gradle.properties").read_text(encoding="utf-8"):
    raise SystemExit("Use a fresh unmodified 26.3 build tree")

# Stage in memory: if a required 26.3 call changed, stop before writing a partial port.
changed = {}


def adapt(p):
    original = s = p.read_text(encoding="utf-8")

    def sub(old, replacement):
        nonlocal s
        if old not in s:
            raise RuntimeError(f"{p.name}: 26.3 source changed: {old!r}")
        s = s.replace(old, replacement)

    if p.name == 'gradle.properties':
        sub('minecraft_version=26.3', 'minecraft_version=26.1')
        sub('0.164.0+26.3', '0.145.1+26.1')
        s, count = re.subn(r'(?m)^version=([\w.-]+)(?:\+26\.3)?$', r'version=\1+26.1', s)
        if count != 1:
            raise RuntimeError('Expected one build version in gradle.properties')
    elif p.name == 'fabric.mod.json':
        sub('26.3', '26.1')
    elif p.name == 'build.gradle':
        sub('modmenu-21.0.0', 'modmenu-18.0.2')
        sub('modmenu:21.0.0', 'modmenu:18.0.2')
        # Iris 1.11 requires Sodium 0.9; 26.1's Sodium branch is 0.8.
        sub('sodium:mc26.3-0.9.4-fabric', 'sodium:mc26.1.1-0.8.9-fabric')
        sub('iris:1.12.3+26.3-fabric', 'iris:1.10.9+26.1-fabric')
        sub('simple-voice-chat:fabric-2.6.27+26.3', 'simple-voice-chat:fabric-2.6.27+26.1.2')
        sub('plasmo-voice:fabric-26.3-2.2.0', 'plasmo-voice:fabric-26.1-2.2.0')
    elif p.name == 'twinly.accesswidener':
        sub('accessible field net/minecraft/client/gui/Gui screen Lnet/minecraft/client/gui/screens/Screen;\n', '')
        sub('net/minecraft/client/gui/Hud ', 'net/minecraft/client/gui/Gui ')
        # 26.1 tracks all loaded empty sections directly, not per-frame chunk deltas.
        s, count = re.subn(
            r'(?m)^\n# TerrainActivation: [^\n]*\n'
            r'(?:accessible (?:class|field|method) net/minecraft/client/multiplayer/ClientChunkCache[^\n]*\n){4}',
            '', s)
        if count != 1 or 'ClientChunkCache$Storage' in s:
            raise RuntimeError('Unexpected chunk tracking access rules for MC 26.1')
    elif p.suffix == '.java':
        # 26.1: Minecraft owns the screen, Gui owns the HUD fields. Do not
        # replace the prefix of net.minecraft.client.gui.screens imports.
        for a, b in [
            ('.gui.hud.isHidden()', '.options.hideGui'),
            ('.gui.hud', '.gui'),
            ('.gui.screen()', '.screen'),
            ('.gui.setScreen(', '.setScreen('),
            ('.gui.overlay()', '.getOverlay()'),
            ('.gameRenderer.mainCamera()', '.gameRenderer.getMainCamera()'),
            ('.levelExtractor', '.levelRenderer'),
            ('InputConstants.Type.KEYBOARD', 'InputConstants.Type.KEYSYM'),
            ('ScreenEvents.afterForeground(', 'ScreenEvents.afterExtract(')
        ]:
            s = s.replace(a, b)
        s = re.sub(r'\.gui\.screen\b', '.screen', s)
        n = p.name
        if n == 'AccountAuth.java':
            sub('com.mojang.authlib.services.MinecraftServicesDiscoveryService', 'com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService')
            sub('MinecraftServicesDiscoveryService.create(mc.proxy)', 'new YggdrasilAuthenticationService(mc.proxy)')
        elif n == 'PcSnapshot.java':
            # In 26.1 getRenderer/getVersion call GL; there is no cached device info.
            # Keep the constant backend name only. Missing fields use PcSnapshot.UNKNOWN.
            sub('var info = device.getDeviceInfo();\n'
                '\t\t\treturn new Renderer(info.name(), info.driverInfo(), info.backendName(),\n'
                '\t\t\t\tinfo.type() == null ? null : info.type().name());',
                'return new Renderer(null, null, device.getBackendName(), null);')
        elif n == 'HubAuthModals.java':
            sub('import com.mojang.blaze3d.Blaze3D;', 'import net.minecraft.util.Util;')
            sub('Blaze3D.openUri', 'Util.getPlatform().openUri')
        elif n == 'LanWorld.java':
            # 26.1 IntegratedServer.publishServer is LAN-only. Still check isPublished and the host ticket.
            sub('import net.minecraft.server.MinecraftServer.MultiplayerScope;\n', '')
            sub('!server.isPublished()\n\t\t\t\t|| server.getMultiplayerScope() != MultiplayerScope.LAN', '!server.isPublished()')
        elif n == 'WaypointNbt.java':
            s = s.replace('Minecraft 26.3 NbtIo', 'Minecraft 26.1 NbtIo')
        elif n == 'GuiScreenMixin.java':
            sub('import net.minecraft.client.gui.Gui;', 'import net.minecraft.client.Minecraft;')
            sub('@Mixin(Gui.class)', '@Mixin(Minecraft.class)')
            sub('Gui gui = (Gui) (Object) this;', 'Minecraft mc = (Minecraft) (Object) this;')
            sub('gui.setScreen(new HubScreen(gui.screen(),', 'mc.setScreen(new HubScreen(mc.screen,')
        elif n == 'GuiMixin.java':
            sub('import net.minecraft.client.gui.Hud;', 'import net.minecraft.client.gui.Gui;')
            sub('@Mixin(Hud.class)', '@Mixin(Gui.class)')
        elif n == 'MinecraftMixin.java':
            sub('"exitWorldAndClose"', '"destroy"')
            sub('Lnet/minecraft/client/GameLoadCookie;', 'Lnet/minecraft/client/Minecraft$GameLoadCookie;')
        elif n == 'GameRendererLoadMixin.java':
            sub('import net.minecraft.client.renderer.GameRenderer;', 'import net.minecraft.client.DeltaTracker;\nimport net.minecraft.client.renderer.GameRenderer;')
            sub('twinly$measureForegroundRender(Operation<Void> original)', 'twinly$measureForegroundRender(DeltaTracker delta, boolean advance, Operation<Void> original)')
            sub('original.call();', 'original.call(delta, advance);')
        elif n == 'LevelExtractorMixin.java':
            sub('net.minecraft.client.renderer.extract.LevelExtractor;', 'net.minecraft.client.renderer.LevelRenderer;')
            sub('LevelExtractor.class', 'LevelRenderer.class')
        elif n == 'RendererSwapPreparationMixin.java':
            # Renderer experiments target the verified 26.3 APIs only. Keep a
            # loadable Mixin descriptor for the common config, but the plugin's
            # exact version predicate rejects it before applying any code.
            s = '''package dev.twinly.mixin.compat;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
public abstract class RendererSwapPreparationMixin {}
'''
        elif n == 'TerrainActivation.java':
            # No delta API before 26.2. Its renderer reads the full cache each frame.
            s = '''package dev.twinly.session;

import net.minecraft.client.multiplayer.ClientLevel;

final class TerrainActivation {
    private TerrainActivation() {}

    static void restore(ClientLevel level) {} // 26.1 has no per-frame chunk tracking deltas.
}
'''
        elif n == 'ChunkDeferral.java':
            sub('chunk.chunkData()', 'chunk.getChunkData()')
            sub('p.x(), p.z()', 'p.getX(), p.getZ()')
        elif n == 'ClientPacketListenerMixin.java':
            sub('packet.x(), packet.z()', 'packet.getX(), packet.getZ()')
        elif n == 'SessionInventory.java':
            sub('stack.get(DataComponents.TOOLTIP_STYLE), true);', 'stack.get(DataComponents.TOOLTIP_STYLE));')
        elif n == 'BrandIcon.java':
            a = s.index('\n\t\t}\n\n\t\t@Override\n\t\tprotected void extractTooltipForNextRenderPass')
            b = s.index('\n\t\t\tMinecraft mc = Minecraft.getInstance();',a)
            s = s[:a] + '\n\t\t\t// 26.1 extracts widget tooltips in the final extractRenderState method.\n\t\t\tif (!isHovered()) return;' + s[b:]
        elif n in ('InventoryLegend.java', 'KeybindModal.java'):
            sub('import dev.twinly.L10n;', 'import dev.twinly.L10n;\nimport net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;')
            s, count = re.subn(r'\b(other|target|drop)\.matches\((?=proposed|candidate|key\)|InputConstants\.Type\.MOUSE)',r'KeyMappingHelper.getBoundKeyOf(\1).equals(',s)
            if count != (2 if n == 'InventoryLegend.java' else 3):
                raise RuntimeError(f"{p.name}: key matching rules changed")
    if s != original:
        changed[p] = s


for relative in ['gradle.properties', 'build.gradle', 'src/main/resources/fabric.mod.json',
                 'src/main/resources/twinly.accesswidener']:
    adapt(base / relative)
for path in sorted((base / 'src/main/java/dev/twinly').rglob('*.java')):
    adapt(path)
for path, source in changed.items():
    path.write_bytes(source.encode('utf-8'))
print('Converted', len(changed), 'source files for 26.1')
