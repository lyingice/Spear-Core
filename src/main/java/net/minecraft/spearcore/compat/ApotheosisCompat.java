package net.minecraft.spearcore.compat;

import net.minecraft.spearcore.SpearcoreMod;
import net.minecraft.spearcore.init.SpearCoreItems;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.RegistryObject;

import java.util.Map;

/**
 * 神化（Apotheosis）兼容 —— Minecraft 1.20.1 版。
 *
 * <p><b>为什么是 IMC 而不是标签</b>：神化 1.20.1（7.x）的物品分类不走 item tag。
 * 反查 {@code dev.shadowsoffire.apotheosis.adventure.loot.LootCategory} 的字节码可以看到
 * {@code forItem(ItemStack)} 的真实顺序是：
 * <ol>
 *   <li>{@code stack.isEmpty()} → {@code NONE}</li>
 *   <li>{@code AdventureConfig.TYPE_OVERRIDES.get(物品注册名)} → 命中就直接返回（优先级最高）</li>
 *   <li>否则按顺序跑各分类的 {@code validator}，而武器类的 validator 全是
 *       {@code ItemStack.canPerformAction(ToolActions.SWORD_DIG / PICKAXE_DIG / SHOVEL_DIG)} 判定</li>
 * </ol>
 * 整个 jar 里没有任何类引用 {@code minecraft:swords} / {@code tools/swords}，所以把长矛塞进
 * {@code #minecraft:swords} 对神化<b>毫无作用</b>；而本模组的 {@code SpearItem} 继承自
 * {@code Item} 且没有覆写 {@code canPerformAction}，{@code SWORD_DIG} 恒为 false，
 * 于是神化永远认不出长矛，重铸台 / 强化台等需要 {@code LootCategory} 的槽位会拒绝它。
 *
 * <p><b>本类的做法</b>：用神化官方开放的 IMC 入口 {@code loot_category_override} 直接登记
 * 「物品 → 分类」，这是 {@code TYPE_OVERRIDES} 的唯一合法写入路径，也优先于上面的第 3 步。
 * 参数由字节码确认：方法名 {@code loot_category_override}（神化内部会 toLowerCase 再匹配），
 * 消息体是 {@code Map.Entry<Item, String>}，字符串必须是 {@code LootCategory} 的 id。
 * 合法 id：{@code bow crossbow pickaxe shovel heavy_weapon helmet chestplate leggings boots
 * shield trident sword none}。
 *
 * <p><b>与 1.21.1 分支的对应关系</b>：1.21.1 的 NeoForge 版神化已经改成数据驱动，本模组在那边用
 * {@code data/apotheosis/data_maps/item/loot_category_overrides.json} 统一登记为
 * {@code apotheosis:melee_weapon}。1.20.1 的神化没有 data map 机制，也没有
 * {@code melee_weapon} 这个合并分类，只能在 {@code sword} / {@code heavy_weapon} 里选一个。
 *
 * <p><b>为什么是 sword</b>：长矛的定位是通用近战武器（和剑共用附魔白名单、可上抢夺/横扫被拒），
 * 词缀池按 {@code sword} 最接近 1.21.1 的 {@code melee_weapon}。若想改用重武器池
 * （斧类那套词缀），把 {@link #CATEGORY} 改成 {@code "heavy_weapon"} 即可，无需其它改动。
 *
 * <p><b>为什么在构造器里发、而不是 FMLCommonSetupEvent</b>：{@code InterModComms.sendTo} 的
 * 消息体是 {@code Supplier}，神化在自己的 setup 阶段才求值，所以
 * <ul>
 *   <li>提前发不会拿到 null：{@code RegistryObject#get()} 在神化读取时才执行，那时注册表已冻结；</li>
 *   <li>也不会输给事件顺序：构造期发出的消息一定早于任何模组的 setup。</li>
 * </ul>
 */
public final class ApotheosisCompat {

    private static final String APOTH_MODID = "apotheosis";
    /** 神化的 IMC 方法名（字节码里是 {@code loot_category_override}，内部 toLowerCase 后匹配）。 */
    private static final String IMC_METHOD = "loot_category_override";
    /** 目标分类 id；见类注释里「为什么是 sword」。 */
    private static final String CATEGORY = "sword";

    private ApotheosisCompat() {
    }

    /** 未安装神化时什么都不做；装了才登记，且只登记一次。 */
    public static void register() {
        if (!ModList.get().isLoaded(APOTH_MODID)) {
            return;
        }
        override(SpearCoreItems.WOODEN_SPEAR);
        override(SpearCoreItems.STONE_SPEAR);
        override(SpearCoreItems.COPPER_SPEAR);
        override(SpearCoreItems.IRON_SPEAR);
        override(SpearCoreItems.GOLDEN_SPEAR);
        override(SpearCoreItems.DIAMOND_SPEAR);
        override(SpearCoreItems.NETHERITE_SPEAR);
        SpearcoreMod.LOGGER.info("[spearcore] 已向神化登记 7 把长矛的 loot category = {}", CATEGORY);
    }

    private static void override(RegistryObject<Item> spear) {
        // Supplier 延迟求值：这里只排队，真正 item 实例在神化处理消息时才取。
        InterModComms.sendTo(APOTH_MODID, IMC_METHOD, () -> Map.entry(spear.get(), CATEGORY));
    }

    /**
     * 自检：在 {@code FMLLoadCompleteEvent}（所有模组 setup 跑完之后）直接用神化自己的
     * {@code LootCategory.forItem(ItemStack)} 判定一次长矛，把结果打进日志。
     *
     * <p>为什么需要它：神化的「Mod {} has overriden the loot category of {} to {}.」是它自己的日志，
     * 级别/是否输出取决于对方的 log4j 配置；而且如果 IMC 消息被它忽略，我们这边会「静默成功」。
     * 这个自检是端到端的：它走的是神化 <b>实际查询时</b> 用的那个方法，能直接证明覆盖有没有生效。
     * 全部走反射，神化不在场或类名变化时只打一条 warn，不会影响启动。
     */
    public static void probe() {
        if (!ModList.get().isLoaded(APOTH_MODID)) {
            return;
        }
        try {
            Class<?> lootCategory = Class.forName("dev.shadowsoffire.apotheosis.loot.LootCategory");
            Object result = lootCategory.getMethod("forItem", ItemStack.class)
                    .invoke(null, new ItemStack(SpearCoreItems.IRON_SPEAR.get()));
            String name = result == null ? "null" : String.valueOf(lootCategory.getMethod("getName").invoke(result));
            SpearcoreMod.LOGGER.info("[spearcore] 神化分类自检：iron_spear → {}（期望 {}）", name, CATEGORY);
        } catch (Throwable t) {
            SpearcoreMod.LOGGER.warn("[spearcore] 神化分类自检失败（可能是神化版本差异）: {}", t.toString());
        }
    }
}
