package oldworld;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.Map;

/**
 * 作り直した資源ワールドの「前の世界」を、同じサーバーの中に数日だけ同居させる。
 *
 * <p>サーバーを増やさずに済ませるための一時プラグイン。
 * <b>期限が来たらワールドごと外すこと。</b> 常駐させる想定では書いていない。
 */
public final class OldWorldMain extends JavaPlugin {

    private String primaryWorld;
    private YamlConfiguration positions;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        FileConfiguration c = getConfig();

        for (Map<?, ?> entry : c.getMapList("worlds")) {
            String folder = str(entry.get("folder"), "");
            String env = str(entry.get("environment"), "NORMAL");
            boolean primary = Boolean.parseBoolean(str(entry.get("primary"), "false"));

            File dir = new File(getServer().getWorldContainer(), folder);
            if (!dir.isDirectory()) {
                getLogger().warning("ワールドのフォルダがありません: " + folder);
                continue;
            }
            World.Environment environment;
            try {
                environment = World.Environment.valueOf(env);
            } catch (IllegalArgumentException e) {
                getLogger().warning("environment が不正です（" + env + "）: " + folder);
                continue;
            }

            World w = getServer().getWorld(folder);
            if (w == null) {
                // 地形を作り直させたいわけではないので、シードもジェネレータも指定しない。
                // 既存のフォルダをそのまま読むだけ。
                w = new WorldCreator(folder).environment(environment).createWorld();
            }
            if (w == null) {
                getLogger().warning("読み込みに失敗: " + folder);
                continue;
            }
            // 旧世界は回収のためだけに開けている。増築や新規生成をさせない。
            w.setAutoSave(true);
            getLogger().info("読み込み: " + folder + "（" + environment + "）");
            if (primary) {
                this.primaryWorld = folder;
            }
        }

        if (c.getBoolean("positions.enabled", true)) {
            File pf = new File(getDataFolder(), c.getString("positions.file", "positions.yml"));
            if (pf.isFile()) {
                this.positions = YamlConfiguration.loadConfiguration(pf);
                ConfigurationSection s = this.positions.getConfigurationSection("positions");
                getLogger().info("ログアウト位置を " + (s == null ? 0 : s.getKeys(false).size()) + " 人分読み込みました");
            } else {
                getLogger().warning("位置ファイルがありません: " + pf.getName() + "（スポーンへ飛ばします）");
            }
        }
    }

    /** config の getMapList は Map&lt;?,?&gt; を返すので、値の取り出しはここに寄せる。 */
    private static String str(Object o, String fallback) {
        return o == null ? fallback : String.valueOf(o);
    }

    private String msg(String key) {
        return ChatColor.translateAlternateColorCodes('&', getConfig().getString("messages." + key, ""));
    }

    /**
     * {@code /oldworld tp <UUID|名前>}
     *
     * <p><b>プレイヤーの入口はこのコマンドではない。</b> warp.sk の {@code /sigenold} が
     * 詠唱・戦闘判定・移動キャンセルを通したあと、コンソールからここを呼ぶ。
     * ここを一般に開けると、その一式を丸ごと飛ばせてしまう。
     */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 2 || !args[0].equalsIgnoreCase("tp")) {
            sender.sendMessage("/oldworld tp <UUID|プレイヤー名>");
            return true;
        }

        Player target = resolve(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "対象が見つかりません: " + args[1]);
            return true;
        }

        World w = this.primaryWorld == null ? null : getServer().getWorld(this.primaryWorld);
        if (w == null) {
            target.sendMessage(msg("no-world"));
            sender.sendMessage(ChatColor.RED + "旧ワールドが読み込まれていません");
            return true;
        }

        Location dest = lastLocation(target);
        boolean restored = dest != null;
        if (dest == null) {
            dest = w.getSpawnLocation();
        }
        target.teleport(dest);
        target.sendMessage(msg(restored ? "moved" : "moved-spawn"));
        if (!restored) {
            target.sendMessage(msg("moved"));
        }
        target.sendMessage(msg("deadline"));
        getLogger().info("移動: " + target.getName() + " → " + dest.getWorld().getName()
                + "（位置復元 " + (restored ? "あり" : "なし") + "）");
        return true;
    }

    /**
     * UUID でも名前でも引ける。
     *
     * <p>warp.sk は UUID で渡してくる。統合版（Geyser）の名前には空白が入り得るので、
     * 名前で渡すと引数が割れる——という理由で向こう側が UUID を選んでいる。
     */
    private Player resolve(String key) {
        try {
            return getServer().getPlayer(java.util.UUID.fromString(key));
        } catch (IllegalArgumentException e) {
            return getServer().getPlayerExact(key);
        }
    }

    /**
     * 旧ワールドでログアウトした位置。分からなければ null。
     *
     * <p>ネザーで落ちた人は旧ネザー側へ返す。オーバーワールドのスポーンへ飛ばすと
     * 拠点から遠く離れて回収にならない。
     */
    private Location lastLocation(Player p) {
        if (this.positions == null) {
            return null;
        }
        ConfigurationSection s = this.positions.getConfigurationSection("positions." + p.getUniqueId());
        if (s == null) {
            return null;
        }
        String dim = s.getString("dim", "minecraft:overworld");
        String folder = this.primaryWorld;
        if (dim.contains("nether")) {
            for (Map<?, ?> entry : getConfig().getMapList("worlds")) {
                if ("NETHER".equals(str(entry.get("environment"), ""))) {
                    folder = str(entry.get("folder"), folder);
                    break;
                }
            }
        }
        World w = getServer().getWorld(folder);
        if (w == null) {
            return null;
        }
        Location loc = new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"));
        return getConfig().getBoolean("positions.safety-check", true) ? lift(loc) : loc;
    }

    /**
     * 埋まりそうな位置なら上へ逃がす。
     *
     * <p>ログアウト位置なので普通は安全だが、旧世界は3日後に消える前提で
     * 誰かが上に建てている可能性がある。窒息死で持ち物を落とさせると本末転倒。
     */
    private Location lift(Location loc) {
        int max = getConfig().getInt("positions.max-lift", 8);
        Location probe = loc.clone();
        for (int i = 0; i <= max; i++) {
            if (probe.getBlock().isPassable() && probe.clone().add(0, 1, 0).getBlock().isPassable()) {
                return probe;
            }
            probe.add(0, 1, 0);
        }
        return loc;
    }
}
