package dev.g1ee.hhtest.dummymod;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A modded food/drink (no vanilla food class): its own effect on finishing, consumed via the CONSUMABLE component. */
public class TonicItem extends Item {
	public static volatile int drunk;

	public TonicItem(Properties properties) {
		super(properties);
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		ItemStack result = super.finishUsingItem(stack, level, entity);
		if (!level.isClientSide()) {
			entity.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200));
			drunk++;
		}
		return result;
	}
}
