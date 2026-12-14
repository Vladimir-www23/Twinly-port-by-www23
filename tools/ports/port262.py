#!/usr/bin/env python3
"""Minecraft 26.2 API adjustments for the disposable copy made by prepare_port.py."""
from pathlib import Path
import re
import sys


root = Path(sys.argv[1]).resolve(strict=True)
if root == Path(__file__).resolve().parents[2] or (root / '.git').exists():
    raise SystemExit('Run tools/prepare_port.py 26.2, not this file on your checkout.')
changes = {}


def replace(file, before, after, count=1):
    path = root / ('src/main/java/dev/twinly/' + file + '.java' if '.' not in file else file)
    s = changes[path] if path in changes else path.read_text(encoding='utf-8')
    if s.count(before) != count:
        raise SystemExit(f'{path.name}: expected {count} occurrence(s) of {before!r}, '
                         f'got {s.count(before)}. No changes written.')
    changes[path] = s.replace(before, after)


# Exact target and SemVer build metadata. Do not imply 26.1.x or 26.3 compatibility.
prop = (root / 'gradle.properties').read_text(encoding='utf-8')
versions = re.findall(r'^version=([^+\s]+)$', prop, re.M)
if len(versions) != 1:
    raise SystemExit('Expected one plain source version in gradle.properties')
replace('gradle.properties', 'version=' + versions[0], 'version=' + versions[0] + '+26.2')
replace('gradle.properties', 'minecraft_version=26.3', 'minecraft_version=26.2')
replace('gradle.properties', 'fabric_api_version=0.164.0+26.3', 'fabric_api_version=0.161.2+26.2')
replace('src/main/resources/fabric.mod.json', '26.3', '26.2', 2)
replace('build.gradle', 'modmenu-21.0.0.jar', 'modmenu-20.0.5.jar')
replace('build.gradle', 'maven.modrinth:modmenu:21.0.0', 'maven.modrinth:modmenu:20.0.5')
# Sodium 0.9.4 declares Iris <=1.11.4 incompatible on 26.2.
replace('build.gradle', 'sodium:mc26.3-0.9.4-fabric', 'sodium:mc26.2-0.9.2-fabric')
replace('build.gradle', 'iris:1.12.3+26.3-fabric', 'iris:1.11.4+26.2-fabric')
replace('build.gradle', 'simple-voice-chat:fabric-2.6.27+26.3', 'simple-voice-chat:fabric-2.6.22+26.2')
replace('build.gradle', 'plasmo-voice:fabric-26.3-2.2.0', 'plasmo-voice:fabric-26.2-2.2.0')

# Public names and signatures verified against the official 26.2 client and authlib.
replace('account/AccountAuth', 'com.mojang.authlib.services.MinecraftServicesDiscoveryService', 'com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService')
replace('account/AccountAuth', 'MinecraftServicesDiscoveryService.create(mc.proxy)', 'new YggdrasilAuthenticationService(mc.proxy)')
replace('mixin/ClientPacketListenerMixin', 'onUpdate(packet, packet.x(), packet.z())', 'onUpdate(packet, packet.getX(), packet.getZ())')
replace('session/ChunkDeferral', 'chunk.chunkData()', 'chunk.getChunkData()')
replace('session/ChunkDeferral', 'ChunkPos.pack(p.x(), p.z())', 'ChunkPos.pack(p.getX(), p.getZ())')
replace('ui/SessionInventory', 'stack.get(DataComponents.TOOLTIP_STYLE), true);', 'stack.get(DataComponents.TOOLTIP_STYLE));')
replace('TwinlyClient', 'InputConstants.Type.KEYBOARD', 'InputConstants.Type.KEYSYM', 3)
replace('ui/KeybindModal', 'InputConstants.Type.KEYBOARD', 'InputConstants.Type.KEYSYM')
replace('ui/HubAuthModals', 'import com.mojang.blaze3d.Blaze3D;', 'import net.minecraft.util.Util;')
replace('ui/HubAuthModals', 'Blaze3D.openUri(', 'Util.getPlatform().openUri(')
replace('mixin/GameRendererLoadMixin', 'import net.minecraft.client.renderer.GameRenderer;', 'import net.minecraft.client.DeltaTracker;\nimport net.minecraft.client.renderer.GameRenderer;')
replace('mixin/GameRendererLoadMixin', 'twinly$measureForegroundRender(Operation<Void>', 'twinly$measureForegroundRender(DeltaTracker delta, boolean renderLevel, Operation<Void>')
replace('mixin/GameRendererLoadMixin', 'original.call();', 'original.call(delta, renderLevel);')

for path, s in changes.items():
    path.write_bytes(s.encode('utf-8'))
print(f'Applied MC 26.2 overlay ({len(changes)} files).')
