package net.latrox.reforging.thaumregistry;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
/** Identity, not merely equal IDs/values: each world owns distinct holders. */
public final class RegistryOwnerChecks {
 private RegistryOwnerChecks(){}
 public static <T> void requireCurrent(Holder<T> holder,Registry<T> registry){
  var key=holder.unwrapKey().orElseThrow(()->new IllegalStateException("Expected a registered aspect holder"));
  var current=registry.get(key).orElseThrow(()->new IllegalStateException("Aspect absent from current registry: "+key));
  if(current!=holder)throw new IllegalStateException("Aspect belongs to another world registry: "+key);
 }
}
