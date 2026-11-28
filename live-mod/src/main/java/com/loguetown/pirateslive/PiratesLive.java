package com.loguetown.pirateslive;

import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;

/**
 * 해적 서버 실시간 리소스(클라 전용).
 * 게임 폴더의 pirates-live/ 를 「늘 켜진 리소스팩」(맨 위)으로 등록한다. 런처가 게임 중에 새 그림 · 소리 · 모델 · 번역을 그 폴더에 받아 두고
 * pirates-live.signal 의 내용을 바꾸면, 2초 안에 게임 안에서 리소스를 다시 읽는다(F3+T 와 같은 동작) — 게임을 다시 켜지 않는다.
 * 코드(모드 jar)는 이 길로 못 바꾼다 — 그건 런처가 미리 받아 두고 재시작한다.
 */
@Mod(value = PiratesLive.ID, dist = Dist.CLIENT)
public final class PiratesLive {
    public static final String ID = "pirates_live";
    static final Logger LOG = LogUtils.getLogger();
    static final String PACK_DIR = "pirates-live", SIGNAL = "pirates-live.signal";
    /** 1.21.1 리소스팩 판 */
    static final int PACK_FORMAT = 34;

    private final Signal signal;
    private int tick;

    public PiratesLive(IEventBus modBus) {
        Path game = FMLPaths.GAMEDIR.get();
        signal = new Signal(game.resolve(SIGNAL));
        modBus.addListener(this::packs);
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    /** pirates-live 폴더와 pack.mcmeta 가 없으면 만든다(첫 실행 · 아직 받은 것이 없을 때) */
    static Path ensurePack() {
        Path dir = FMLPaths.GAMEDIR.get().resolve(PACK_DIR);
        try {
            Files.createDirectories(dir);
            Path meta = dir.resolve("pack.mcmeta");
            if (!Files.exists(meta))
                Files.writeString(meta, "{\"pack\":{\"pack_format\":" + PACK_FORMAT + ",\"description\":\"Pirates live resources\"}}", StandardCharsets.UTF_8);
        } catch (Exception e) { LOG.warn("[pirates_live] 폴더를 못 만듦: {}", e.toString()); }
        return dir;
    }

    private void packs(AddPackFindersEvent e) {
        if (e.getPackType() != PackType.CLIENT_RESOURCES) return;
        e.addRepositorySource(consumer -> {
            Path dir = ensurePack();
            PackLocationInfo info = new PackLocationInfo(ID, Component.literal("해적 서버 실시간 리소스"), PackSource.BUILT_IN, Optional.empty());
            // required = 늘 켜짐(끌 수 없음), 맨 위 — 다른 리소스팩보다 앞선다
            Pack pack = Pack.readMetaAndCreate(info, new PathPackResources.PathResourcesSupplier(dir), PackType.CLIENT_RESOURCES,
                    new PackSelectionConfig(true, Pack.Position.TOP, false));
            if (pack != null) consumer.accept(pack);
            else LOG.warn("[pirates_live] 리소스팩을 못 만듦(pack.mcmeta 확인): {}", dir);
        });
    }

    private void onTick(ClientTickEvent.Post e) {
        if (++tick % 40 != 0) return;                 // 2초마다
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return;          // 이미 읽는 중이면 다음에
        String now = signal.changed();
        if (now == null) return;
        LOG.info("[pirates_live] 새 리소스 신호({}) — 게임 안에서 다시 읽음", now);
        mc.reloadResourcePacks().thenRun(() -> mc.execute(() -> SystemToast.addOrUpdate(mc.getToasts(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                Component.literal("업데이트 적용됨"), Component.literal("새 그림 · 소리를 게임을 끄지 않고 적용했습니다"))));
    }
}
