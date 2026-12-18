import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import com.google.gson.*;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.irisshaders.iris.pipeline.IrisPipelines;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.vertices.IrisVertexFormats;
import net.mehvahdjukaar.amendments.client.ModRenderTypes;
import net.latrox.reforging.iris.IrisBridgeTemplate;

public final class AmendmentsIrisTest {
 static List<String> checks=new ArrayList<>();
 static void check(String s,boolean ok){if(!ok)throw new AssertionError(s);checks.add(s);}
 static Map<?,?> map(String name)throws Exception{var f=IrisPipelines.class.getDeclaredField(name);f.setAccessible(true);return (Map<?,?>)f.get(null);}
 static ShaderKey key(Map<?,?> map,RenderPipeline p){return (ShaderKey)((it.unimi.dsi.fastutil.Function<?,?>)map.get(p)).get(null);}
 static void rejected(String name,RenderPipeline p,Map<?,?> main,Map<?,?> shadow){IrisBridgeTemplate.reforging$bindKnown(p,main,shadow);check(name,!main.containsKey(p)&&!shadow.containsKey(p));}
 public static void main(String[]args)throws Exception{
  var p=ModRenderTypes.ENTITY_LIT_PIPELINE;
  var main=map("coreShaderMap");var shadow=map("coreShaderMapShadow");
  var blend=p.getColorTargetState();var depth=p.getDepthStencilState();var defines=p.getShaderDefines();var format=p.getVertexFormat();
  check("native Amendments pipeline starts unbound",!main.containsKey(p)&&!shadow.containsKey(p));
  IrisBridgeTemplate.reforging$bindKnown(p,main,shadow);
  check("native opaque fullbright cutout maps to fullbright alpha 0.1 key",key(main,p)==ShaderKey.ENTITIES_EYES_TRANS);
  check("native shadow uses cutout key",key(shadow,p)==ShaderKey.SHADOW_ENTITIES_CUTOUT);
  check("native blend/depth/defines/vertex object identities preserved",p.getColorTargetState()==blend&&p.getDepthStencilState()==depth&&p.getShaderDefines()==defines&&p.getVertexFormat()==format);
  check("native lookup returns mapped key",IrisPipelines.getPipeline(null,p)==ShaderKey.ENTITIES_EYES_TRANS);
  var extended=p.toBuilder().withVertexFormat(IrisVertexFormats.ENTITY,VertexFormat.Mode.QUADS).build();
  IrisBridgeTemplate.reforging$bindKnown(extended,main,shadow);check("Iris-extended entity vertex format maps",key(main,extended)==ShaderKey.ENTITIES_EYES_TRANS);
  Object oldMain=main.get(p),oldShadow=shadow.get(p);IrisBridgeTemplate.reforging$bindKnown(p,main,shadow);
  check("repeat preserves native map entries",oldMain==main.get(p)&&oldShadow==shadow.get(p));
  var partial=p.toBuilder().build();IrisPipelines.assignPipeline(partial,ShaderKey.ENTITIES_CUTOUT);IrisBridgeTemplate.reforging$bindKnown(partial,main,shadow);
  check("existing third-party main mapping retained",key(main,partial)==ShaderKey.ENTITIES_CUTOUT&&key(shadow,partial)==ShaderKey.SHADOW_ENTITIES_CUTOUT);
  var partialShadow=p.toBuilder().build();IrisPipelines.assignPipelineShadow(partialShadow,ShaderKey.SHADOW_PARTICLES);IrisBridgeTemplate.reforging$bindKnown(partialShadow,main,shadow);
  check("existing third-party shadow mapping retained",key(main,partialShadow)==ShaderKey.ENTITIES_EYES_TRANS&&key(shadow,partialShadow)==ShaderKey.SHADOW_PARTICLES);
  rejected("changed vertex format rejected",p.toBuilder().withVertexFormat(DefaultVertexFormat.PARTICLE,VertexFormat.Mode.QUADS).build(),main,shadow);
  rejected("changed primitive mode rejected",p.toBuilder().withVertexFormat(format,VertexFormat.Mode.TRIANGLES).build(),main,shadow);
  rejected("changed alpha cutoff rejected",RenderPipeline.builder(RenderPipelines.ENTITY_EMISSIVE_SNIPPET).withLocation(p.getLocation()).withShaderDefine("ALPHA_CUTOUT",0.5f).withShaderDefine("NO_CARDINAL_LIGHTING").withShaderDefine("NO_OVERLAY").withCull(false).build(),main,shadow);
  rejected("extra shader flag rejected",p.toBuilder().withShaderDefine("UNKNOWN").build(),main,shadow);
  rejected("changed culling rejected",p.toBuilder().withCull(true).build(),main,shadow);
  rejected("changed blending rejected",p.toBuilder().withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build(),main,shadow);
  rejected("changed depth rejected",p.toBuilder().withDepthStencilState(new DepthStencilState(com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL,false)).build(),main,shadow);
  rejected("same ID without emissive semantics rejected",RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET).withLocation(p.getLocation()).build(),main,shadow);
  rejected("unknown pipeline left untouched",p.toBuilder().withLocation(Identifier.parse("test:unknown")).build(),main,shadow);
  // Execute getPipeline on the transformed original Iris class, not only the template.
  byte[] transformed=Files.readAllBytes(Path.of(args[0]).resolve("tests/IrisPipelines-transformed.class"));
  var fixed=new ClassLoader(AmendmentsIrisTest.class.getClassLoader()){Class<?> make(){return defineClass(null,transformed,0,transformed.length);}}.make();
  var lookup=Arrays.stream(fixed.getMethods()).filter(m->m.getName().equals("getPipeline")).findFirst().orElseThrow();
  var fresh=p.toBuilder().build();check("transformed native Iris lookup executes Amendments branch",lookup.invoke(null,null,fresh)==ShaderKey.ENTITIES_EYES_TRANS);
  var report=new LinkedHashMap<String,Object>();report.put("status","PASS_NATIVE_AMENDMENTS_PIPELINE");report.put("checks",checks);report.put("pipeline",Map.of("location",p.getLocation().toString(),"blend",blend.toString(),"depth",depth.toString(),"defines",defines.toString(),"cull",p.isCull()));
  report.put("testIsolation","Actual unchanged Amendments ModRenderTypes class and native MC/Iris APIs; test-only Amendments.res namespace helper and Iris logger host avoid application bootstrap.");report.put("liveVisualAcceptance","PENDING");
  Files.writeString(Path.of(args[0]).resolve("tests/amendments-results.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));System.out.println("PASS "+checks.size()+" Amendments checks");
 }
}
