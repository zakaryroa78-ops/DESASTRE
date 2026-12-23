package com.example.examplemod;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

@Mod("examplemod")
public class ExampleMod {

    // Cada desastre activo devuelve true cuando termina
    private interface Desastre { boolean tick(); }

    private static final String[] NOMBRES = {"meteorito", "granizo", "tormenta", "terremoto",
            "volcan", "tornado", "huracan", "arena", "tsunami"};

    private final List<Desastre> activos = new ArrayList<>();
    private boolean automatico = true;
    private int espera = siguienteEspera();

    public ExampleMod() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    // Entre 10 y 15 minutos (20 ticks = 1 segundo)
    private static int siguienteEspera() {
        return 12000 + (int) (Math.random() * 6000);
    }

    @SubscribeEvent
    public void comandos(RegisterCommandsEvent event) {
        var raiz = Commands.literal("desastre").requires(s -> s.hasPermission(2));
        for (String nombre : NOMBRES) {
            raiz.then(Commands.literal(nombre)
                .then(Commands.argument("magnitud", IntegerArgumentType.integer(1, 10))
                    .executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        lanzar(nombre, p, IntegerArgumentType.getInteger(ctx, "magnitud"));
                        return 1;
                    })));
        }
        raiz.then(Commands.literal("parar").executes(ctx -> { activos.clear(); return 1; }));
        raiz.then(Commands.literal("auto")
            .then(Commands.literal("si").executes(ctx -> { automatico = true; return 1; }))
            .then(Commands.literal("no").executes(ctx -> { automatico = false; return 1; })));
        event.getDispatcher().register(raiz);
    }

    @SubscribeEvent
    public void cadaTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (automatico && --espera <= 0) {
            espera = siguienteEspera();
            List<ServerPlayer> jugadores = server.overworld().players();
            if (!jugadores.isEmpty()) {
                RandomSource azar = server.overworld().random;
                ServerPlayer p = jugadores.get(azar.nextInt(jugadores.size()));
                // Las magnitudes altas salen menos veces
                int mag = 1 + Math.min(azar.nextInt(10), azar.nextInt(10));
                lanzar(NOMBRES[azar.nextInt(NOMBRES.length)], p, mag);
            }
        }
        activos.removeIf(Desastre::tick);
    }

    @SubscribeEvent
    public void alCerrar(ServerStoppingEvent event) {
        activos.clear();
    }

    private void lanzar(String nombre, ServerPlayer p, int m) {
        ServerLevel level = p.serverLevel();
        avisar(level, "§c¡ALERTA! " + nombre.toUpperCase() + " magnitud " + m);
        switch (nombre) {
            case "meteorito" -> meteorito(p, m);
            case "granizo" -> granizo(p, m);
            case "tormenta" -> tormenta(p, m);
            case "terremoto" -> terremoto(p, m);
            case "volcan" -> volcan(p, m);
            case "tornado" -> tornado(p, m);
            case "huracan" -> huracan(p, m);
            case "arena" -> arena(p, m);
            case "tsunami" -> tsunami(p, m);
        }
    }

    // ================= AYUDAS =================
    private static void particulas(ServerLevel level, ParticleOptions tipo, double x, double y, double z,
                                   int cantidad, double ancho, double velocidad) {
        for (ServerPlayer p : level.players()) {
            level.sendParticles(p, tipo, true, x, y, z, cantidad, ancho, ancho, ancho, velocidad);
        }
    }

    private static void avisar(ServerLevel level, String texto) {
        for (ServerPlayer p : level.players()) p.sendSystemMessage(Component.literal(texto));
    }

    // No rompe bedrock, cofres ni hornos
    private static boolean rompible(ServerLevel level, BlockPos pos, BlockState e) {
        return !e.isAir() && !e.hasBlockEntity() && e.getDestroySpeed(level, pos) >= 0;
    }

    private static void quitar(ServerLevel level, BlockPos pos) {
        if (level.isLoaded(pos) && rompible(level, pos, level.getBlockState(pos))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    private static int suelo(ServerLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
    }

    private static BlockPos alAzar(ServerLevel level, BlockPos c, int radio) {
        int x = c.getX() + level.random.nextInt(radio * 2 + 1) - radio;
        int z = c.getZ() + level.random.nextInt(radio * 2 + 1) - radio;
        return new BlockPos(x, suelo(level, x, z) - 1, z);
    }

    private static List<LivingEntity> cerca(ServerLevel level, BlockPos c, double radio) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(c).inflate(radio));
    }

    private static void empujar(LivingEntity e, double x, double y, double z) {
        e.push(x, y, z);
        e.hurtMarked = true;
    }

    // Arranca un bloque y lo manda volando
    private static void lanzarBloque(ServerLevel level, BlockPos pos, double vx, double vy, double vz) {
        if (!level.isLoaded(pos)) return;
        BlockState e = level.getBlockState(pos);
        if (!rompible(level, pos, e) || !e.getFluidState().isEmpty()) return;
        FallingBlockEntity b = FallingBlockEntity.fall(level, pos, e);
        b.setDeltaMovement(vx, vy, vz);
        b.hurtMarked = true;
        b.dropItem = false;
    }

    private static boolean fragil(BlockState e) {
        return e.is(BlockTags.LEAVES) || e.is(Tags.Blocks.GLASS) || e.is(Tags.Blocks.GLASS_PANES)
                || e.is(BlockTags.CROPS);
    }

    private static boolean madera(BlockState e) {
        return e.is(BlockTags.PLANKS) || e.is(BlockTags.LOGS) || e.is(BlockTags.WOODEN_STAIRS)
                || e.is(BlockTags.WOODEN_SLABS);
    }

    private static void onda(ServerLevel level, BlockPos c, double alcance, int m) {
        Vec3 centro = Vec3.atCenterOf(c);
        for (LivingEntity e : cerca(level, c, alcance)) {
            double dist = e.position().distanceTo(centro);
            if (dist > alcance) continue;
            double f = 1 - dist / alcance;
            e.hurt(level.damageSources().explosion(null, null), (float) (4 * m * f));
            Vec3 d = e.position().subtract(centro).normalize();
            empujar(e, d.x * m * f * 0.5, 0.5 + m * f * 0.2, d.z * m * f * 0.5);
        }
        particulas(level, ParticleTypes.EXPLOSION_EMITTER, c.getX(), c.getY(), c.getZ(), 4 * m, alcance * 0.2, 0);
        level.playSound(null, c, SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, 4F + m * 2, 0.5F);
    }

    private static BlockPos apunta(ServerPlayer p) {
        Vec3 v = p.pick(200, 0, false).getLocation();
        int x = (int) Math.floor(v.x), z = (int) Math.floor(v.z);
        return new BlockPos(x, suelo(p.serverLevel(), x, z), z);
    }

    private static Vec3 frente(ServerPlayer p) {
        Vec3 v = p.getLookAngle();
        return new Vec3(v.x, 0, v.z).normalize();
    }

    // ================= METEORITO =================
    private void meteorito(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos destino = apunta(player);
        Vec3 fin = Vec3.atCenterOf(destino), inicio = fin.add(60, 110, 40);
        int[] t = {0};
        activos.add(() -> {
            Vec3 pos = inicio.lerp(fin, ++t[0] / 60.0);
            particulas(level, ParticleTypes.LAVA, pos.x, pos.y, pos.z, 8 * m, m * 0.3, 0);
            particulas(level, ParticleTypes.FLAME, pos.x, pos.y, pos.z, 30 * m, m * 0.4, 0.05);
            particulas(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, pos.x, pos.y, pos.z, 5 * m, m * 0.3, 0.01);
            if (t[0] < 60) return false;
            crater(level, destino, 4 + 3 * m);
            onda(level, destino, 10 + 6 * m, m);
            return true;
        });
    }

    private void crater(ServerLevel level, BlockPos c, int r) {
        int hondo = r / 2;
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-r - 2, -hondo - 2, -r - 2), c.offset(r + 2, r, r + 2))) {
            double dx = pos.getX() - c.getX(), dy = pos.getY() - c.getY(), dz = pos.getZ() - c.getZ();
            double alto = dy < 0 ? hondo : r;
            double d = Math.sqrt((dx * dx + dz * dz) / (r * r) + dy * dy / (alto * alto));
            if (d <= 1) {
                quitar(level, pos);
            } else if (d <= 1.15 && dy <= 0 && level.isLoaded(pos) && rompible(level, pos, level.getBlockState(pos))) {
                float n = level.random.nextFloat();
                level.setBlock(pos, (n < 0.15F ? Blocks.MAGMA_BLOCK : n < 0.6F ? Blocks.BLACKSTONE
                        : Blocks.BASALT).defaultBlockState(), 2);
            }
        }
    }

    // ================= GRANIZO =================
    private void granizo(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        ItemParticleOption hielo = new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.ICE));
        int[] t = {0};
        activos.add(() -> {
            for (int i = 0; i < 20 * m; i++) {
                double x = c.getX() + level.random.nextInt(80) - 40;
                double z = c.getZ() + level.random.nextInt(80) - 40;
                double y = c.getY() + 8 + level.random.nextInt(12);
                for (ServerPlayer p : level.players()) level.sendParticles(p, hielo, true, x, y, z, 0, 0, -1, 0, 1.2);
            }
            for (int i = 0; i < 2 * m; i++) {
                BlockPos pos = alAzar(level, c, 40);
                BlockState e = level.getBlockState(pos);
                if (fragil(e) || (m >= 7 && madera(e))) level.destroyBlock(pos, false);
            }
            if (++t[0] % 20 == 0) {
                for (LivingEntity e : cerca(level, c, 40)) {
                    if (level.canSeeSky(e.blockPosition().above())) {
                        e.hurt(level.damageSources().freeze(), 1 + m / 2F);
                    }
                }
            }
            return t[0] >= 600;
        });
    }

    // ================= TORMENTA ELÉCTRICA =================
    private void tormenta(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        level.setWeatherParameters(0, 800, true, true);
        int[] t = {0};
        activos.add(() -> {
            if (++t[0] % Math.max(3, 33 - 3 * m) == 0) {
                BlockPos pos = alAzar(level, c, 20 + 3 * m).above();
                LightningBolt rayo = EntityType.LIGHTNING_BOLT.create(level);
                if (rayo != null) {
                    rayo.moveTo(Vec3.atBottomCenterOf(pos));
                    level.addFreshEntity(rayo);
                }
                if (m >= 7) crater(level, pos, m - 5);
            }
            return t[0] >= 600;
        });
    }

    // ================= TERREMOTO =================
    private void terremoto(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        Vec3 dir = frente(player), lado = new Vec3(-dir.z, 0, dir.x);
        int largo = 40 + 12 * m, ancho = 1 + m / 2, hondo = 8 + 5 * m;
        Vec3 origen = Vec3.atCenterOf(c).add(dir.scale(8));
        int[] avance = {0};
        activos.add(() -> {
            int i = avance[0]++;
            Vec3 p = origen.add(dir.scale(i)).add(lado.scale(Math.sin(i * 0.2) * 4));
            // La grieta es angosta en las puntas y ancha en el centro
            int w = (int) Math.round(ancho * Math.sin(Math.PI * i / largo));
            for (int a = -w; a <= w; a++) {
                int x = (int) Math.floor(p.x + lado.x * a), z = (int) Math.floor(p.z + lado.z * a);
                int arriba = suelo(level, x, z);
                int abajo = Math.max(level.getMinBuildHeight() + 1, arriba - hondo);
                for (int y = arriba; y >= abajo; y--) quitar(level, new BlockPos(x, y, z));
            }
            particulas(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, p.x, suelo(level, (int) p.x, (int) p.z), p.z, 10, w, 0.02);
            if (i % 6 == 0) {
                level.playSound(null, BlockPos.containing(p), SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, 5F, 0.4F);
                for (LivingEntity e : cerca(level, c, largo)) {
                    if (e.onGround()) {
                        empujar(e, (level.random.nextDouble() - 0.5) * m * 0.1, 0.1 + m * 0.02,
                                (level.random.nextDouble() - 0.5) * m * 0.1);
                    }
                }
            }
            return avance[0] > largo;
        });
    }

    // ================= VOLCÁN =================
    private void volcan(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos base = apunta(player);
        int radio = 10 + 2 * m, alto = 8 + 2 * m;
        int[] t = {0};
        activos.add(() -> {
            int paso = t[0]++;
            if (paso <= alto) { // crece una capa cada tick
                int r = radio - (radio - 3) * paso / alto;
                for (int x = -r; x <= r; x++) {
                    for (int z = -r; z <= r; z++) {
                        BlockPos pos = base.offset(x, paso, z);
                        if (x * x + z * z <= r * r && level.isLoaded(pos) && level.getBlockState(pos).canBeReplaced()) {
                            level.setBlock(pos, (level.random.nextInt(6) == 0 ? Blocks.BLACKSTONE
                                    : Blocks.BASALT).defaultBlockState(), 2);
                        }
                    }
                }
                return false;
            }
            BlockPos boca = base.above(alto + 1);
            if (paso == alto + 20) {
                onda(level, boca, 25 + 6 * m, m);
                crater(level, boca, 3 + m / 2);
                level.setBlock(boca.below(2), Blocks.LAVA.defaultBlockState(), 3);
            }
            if (paso > alto + 20) {
                particulas(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, boca.getX(), boca.getY() + 5, boca.getZ(), 4 * m, 3, 0.05);
                particulas(level, ParticleTypes.LAVA, boca.getX(), boca.getY(), boca.getZ(), 3 * m, 2, 0);
                if (paso % Math.max(2, 12 - m) == 0) { // bolas de fuego
                    RandomSource a = level.random;
                    SmallFireball bola = new SmallFireball(level, boca.getX(), boca.getY() + 8, boca.getZ(),
                            a.nextDouble() - 0.5, -0.1 - a.nextDouble() * 0.5, a.nextDouble() - 0.5);
                    level.addFreshEntity(bola);
                }
            }
            return paso >= alto + 400;
        });
    }

    // ================= TORNADO =================
    private void tornado(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        Vec3 dir = frente(player);
        Vec3 origen = player.position().add(dir.scale(50));
        int radio = 3 + m;
        int[] t = {0};
        activos.add(() -> {
            int paso = t[0]++;
            Vec3 p = origen.subtract(dir.scale(paso * 0.15)); // viene hacia ti
            int y = suelo(level, (int) p.x, (int) p.z);
            BlockPos c = BlockPos.containing(p.x, y, p.z);

            // Embudo
            for (int h = 0; h < 30 + 2 * m; h += 2) {
                double r = 1 + h * radio / 30.0;
                for (int k = 0; k < 3; k++) {
                    double a = paso * 0.4 + h * 0.3 + k * 2.09;
                    particulas(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, p.x + Math.cos(a) * r, y + h,
                            p.z + Math.sin(a) * r, 1, 0.5, 0);
                }
            }
            // Arranca bloques
            for (int i = 0; i < m; i++) {
                BlockPos pos = alAzar(level, c, radio);
                double a = Math.atan2(pos.getZ() - p.z, pos.getX() - p.x) + Math.PI / 2;
                lanzarBloque(level, pos, Math.cos(a) * 0.8, 0.9, Math.sin(a) * 0.8);
            }
            // Succiona
            for (LivingEntity e : cerca(level, c, radio * 3)) {
                Vec3 h = new Vec3(p.x - e.getX(), 0, p.z - e.getZ()).normalize();
                empujar(e, (h.x - h.z) * 0.02 * m, 0.04 + 0.008 * m, (h.z + h.x) * 0.02 * m);
                if (paso % 20 == 0) e.hurt(level.damageSources().generic(), m / 2F);
            }
            return paso >= 600;
        });
    }

    // ================= HURACÁN =================
    private void huracan(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        level.setWeatherParameters(0, 1200, true, m >= 5);
        int radio = 30 + 5 * m;
        int[] t = {0};
        activos.add(() -> {
            int paso = t[0]++;
            double a = paso * 0.01; // el viento va girando
            double vx = Math.cos(a), vz = Math.sin(a);
            for (int i = 0; i < 30; i++) {
                BlockPos pos = alAzar(level, c, radio).above(1 + level.random.nextInt(10));
                for (ServerPlayer p : level.players()) {
                    level.sendParticles(p, ParticleTypes.CLOUD, true, pos.getX(), pos.getY(), pos.getZ(), 0, vx, 0, vz, 1.5);
                }
            }
            for (int i = 0; i < 2 * m; i++) {
                BlockPos pos = alAzar(level, c, radio);
                BlockState e = level.getBlockState(pos);
                if (fragil(e) || (m >= 4 && madera(e))) lanzarBloque(level, pos, vx, 0.5, vz);
            }
            for (LivingEntity e : cerca(level, c, radio)) {
                if (level.canSeeSky(e.blockPosition().above())) empujar(e, vx * 0.012 * m, 0, vz * 0.012 * m);
            }
            return paso >= 1200;
        });
    }

    // ================= TORMENTA DE ARENA =================
    private void arena(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        Vec3 dir = frente(player), lado = new Vec3(-dir.z, 0, dir.x);
        Vec3 origen = player.position().add(dir.scale(60));
        DustParticleOptions polvo = new DustParticleOptions(new Vector3f(0.76F, 0.58F, 0.36F), 4F);
        int ancho = 20 + 5 * m;
        int[] t = {0};
        activos.add(() -> {
            int paso = t[0]++;
            Vec3 p = origen.subtract(dir.scale(paso * 0.25)); // muro que avanza
            for (int i = 0; i < 40 + 10 * m; i++) {
                Vec3 q = p.add(lado.scale(level.random.nextInt(ancho * 2) - ancho));
                particulas(level, polvo, q.x, q.y + level.random.nextInt(8 + 2 * m), q.z, 3, 1.5, 0);
            }
            for (LivingEntity e : cerca(level, BlockPos.containing(p), ancho)) {
                Vec3 rel = e.position().subtract(p);
                if (Math.abs(rel.dot(dir)) < 25 && level.canSeeSky(e.blockPosition().above())) {
                    e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60));
                    empujar(e, -dir.x * 0.008 * m, 0, -dir.z * 0.008 * m);
                    if (m >= 5 && paso % 40 == 0) e.hurt(level.damageSources().generic(), m / 3F);
                }
            }
            if (paso % 4 == 0) { // deja arena en el suelo
                BlockPos pos = alAzar(level, BlockPos.containing(p), ancho / 2).above();
                if (level.getBlockState(pos).canBeReplaced()) level.setBlock(pos, Blocks.SAND.defaultBlockState(), 3);
            }
            return paso >= 500;
        });
    }

    // ================= TSUNAMI =================
    private void tsunami(ServerPlayer player, int m) {
        ServerLevel level = player.serverLevel();
        Vec3 dir = frente(player), lado = new Vec3(-dir.z, 0, dir.x);
        Vec3 origen = player.position().add(dir.scale(50));
        int base = player.blockPosition().getY();
        int alto = 3 + 2 * m, ancho = 15 + 4 * m, recorrido = 90 + 10 * m, grosor = 6;
        List<List<BlockPos>> franjas = new ArrayList<>();
        int[] t = {0};
        activos.add(() -> {
            if (t[0]++ % 2 != 0) return false;
            int i = franjas.size();
            Vec3 p = origen.subtract(dir.scale(i));
            List<BlockPos> puesta = new ArrayList<>();
            for (int a = -ancho; a <= ancho; a++) {
                for (int h = 0; h < alto; h++) {
                    BlockPos pos = BlockPos.containing(p.x + lado.x * a, base + h, p.z + lado.z * a);
                    if (!level.isLoaded(pos)) continue;
                    BlockState e = level.getBlockState(pos);
                    boolean arrasa = fragil(e) || (m >= 4 && madera(e)) || (m >= 8 && rompible(level, pos, e));
                    if (e.canBeReplaced() || arrasa) {
                        level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
                        puesta.add(pos);
                    }
                }
            }
            franjas.add(puesta);
            particulas(level, ParticleTypes.CLOUD, p.x, base + alto, p.z, 30, ancho * 0.4, 0.02);
            for (LivingEntity e : cerca(level, BlockPos.containing(p.x, base, p.z), ancho)) {
                if (e.isInWater() && Math.abs(e.position().subtract(p).dot(dir)) < grosor) {
                    empujar(e, -dir.x * 0.1 * m, 0.1, -dir.z * 0.1 * m);
                    e.hurt(level.damageSources().drown(), m / 2F);
                }
            }
            // La ola se retira por detrás y deja todo inundado
            if (i >= grosor) {
                for (BlockPos pos : franjas.get(i - grosor)) {
                    if (pos.getY() > base + m / 4) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
                franjas.get(i - grosor).clear();
            }
            if (franjas.size() < recorrido) return false;
            for (List<BlockPos> f : franjas) {
                for (BlockPos pos : f) {
                    if (pos.getY() > base + m / 4) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            return true;
        });
    }
}
