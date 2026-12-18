package net.latrox.reforging.pluginbridge;

import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.TypeWrapperRegistry;
import dev.architectury.hooks.fluid.forge.FluidStackHooksForge;

/** Restore the small omitted Architectury fluid wrapper using current native APIs. */
public final class ArchitecturyFluidsPlugin implements KubeJSPlugin {
 @Override public void registerTypeWrappers(TypeWrapperRegistry registry){
  if(!registry.hasTypeWrapper(dev.architectury.fluid.FluidStack.class)){
   registry.registerAlias(dev.architectury.fluid.FluidStack.class,net.neoforged.neoforge.fluids.FluidStack.class,FluidStackHooksForge::fromForge);
  }
 }
}
