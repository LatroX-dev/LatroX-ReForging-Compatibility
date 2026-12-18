import java.nio.file.*;
import java.security.*;
import java.lang.reflect.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import com.google.gson.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.irisshaders.iris.pipeline.IrisPipelines;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.vertices.IrisVertexFormats;
import net.latrox.reforging.iris.*;

public class NativeIrisTests implements Opcodes {
 static List<String> checks=new ArrayList<>();
 static void check(String label,boolean ok){if(!ok)throw new AssertionError(label);checks.add(label);}
 static ClassNode node(byte[] b){var n=new ClassNode();new ClassReader(b).accept(n,0);return n;}
 static byte[] methodBytes(MethodNode m){var w=new ClassWriter(0);w.visit(V25,ACC_PUBLIC,"OnlyMethod",null,"java/lang/Object",null);m.accept(w);return w.toByteArray();}
 static Map<?,?> map(String name)throws Exception{var f=IrisPipelines.class.getDeclaredField(name);f.setAccessible(true);return (Map<?,?>)f.get(null);}
 static ShaderKey binding(Map<?,?> values,RenderPipeline p){return (ShaderKey)((it.unimi.dsi.fastutil.Function<?,?>)values.get(p)).get(null);}
 public static void main(String[] args)throws Exception{
  Path base=Path.of(args[0]);byte[] bytes=Files.readAllBytes(base.resolve("build/IrisPipelines.class"));
  IrisPipelineProvider.verify(MessageDigest.getInstance("SHA-256").digest(bytes));check("exact original class accepted",true);
  try{IrisPipelineProvider.verify(new byte[32]);throw new AssertionError("missing hash guard");}catch(IllegalStateException expected){check("changed upstream rejected",true);}
  var original=node(bytes);var fixed=node(bytes);IrisPipelineProvider.rewrite(fixed);
  int changed=0;for(var before:original.methods){var after=fixed.methods.stream().filter(m->m.name.equals(before.name)&&m.desc.equals(before.desc)).findFirst().orElseThrow();if(!Arrays.equals(methodBytes(before),methodBytes(after)))changed++;}
  check("one lookup method changed and one bridge added",changed==1&&fixed.methods.size()==original.methods.size()+1);
  for(var m:fixed.methods)if((m.access&(ACC_ABSTRACT|ACC_NATIVE))==0)new Analyzer<>(new BasicVerifier()).analyze(fixed.name,m);
  check("all transformed methods pass ASM verifier",true);
  try{IrisPipelineProvider.rewrite(fixed);throw new AssertionError("double rewrite");}catch(IllegalStateException expected){check("double rewrite rejected",true);}
  Map<?,?> main=map("coreShaderMap"),shadow=map("coreShaderMapShadow");
  // Real MC pipeline/vertex formats and real Iris API/maps; no graphics context.
  for(String id:List.of("alexsmobs:pipeline/ghost_pickaxe","alexsmobs:pipeline/underminer","geckolib:pipeline/emissive","thaumaturge:pipeline/fx_translucent","thaumaturge:pipeline/fx_additive","thaumaturge:pipeline/fx_additive_alpha_test","thaumaturge:pipeline/fx_additive_no_depth","thaumaturge:pipeline/fx_translucent_no_depth")){
   boolean particle=id.startsWith("thaumaturge:");
   var builder=RenderPipeline.builder(particle?RenderPipelines.PARTICLE_SNIPPET:RenderPipelines.ENTITY_SNIPPET).withLocation(Identifier.parse(id));
   if(id.contains("emissive")||id.contains("underminer"))builder.withShaderDefine("EMISSIVE");
   var pipeline=builder.build();
   check(id+" initially unmapped",!main.containsKey(pipeline)&&!shadow.containsKey(pipeline));
   IrisBridgeTemplate.reforging$bindKnown(pipeline,main,shadow);
   check(id+" main and shadow registered",main.containsKey(pipeline)&&shadow.containsKey(pipeline));
   Object a=main.get(pipeline),b=shadow.get(pipeline);
   IrisBridgeTemplate.reforging$bindKnown(pipeline,main,shadow);
   check(id+" repeated lookup preserves bindings",a==main.get(pipeline)&&b==shadow.get(pipeline));
   var key=IrisPipelines.getPipeline(null,pipeline);
   check(id+" native Iris returns expected shader vertex format",key!=null&&key.getVertexFormat()==(particle?DefaultVertexFormat.PARTICLE:IrisVertexFormats.ENTITY));
   if(!particle){
    var extended=RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET).withLocation(Identifier.parse(id)).withVertexFormat(IrisVertexFormats.ENTITY,VertexFormat.Mode.QUADS).build();
    IrisBridgeTemplate.reforging$bindKnown(extended,main,shadow);
    check(id+" extended shader vertex format accepted",main.containsKey(extended)&&shadow.containsKey(extended));
   }
  }
  // Execute the exact installed Thaumaturge definitions, including their original state.
  Class<?> tt=Class.forName("com.leclowndu93150.thaumaturge.client.effect.pipeline.TTRenderPipelines");
  List<Map<String,Object>> actualPipelines=new ArrayList<>();
  for(String field:List.of("FX_ADDITIVE","FX_ADDITIVE_ALPHA_TEST","FX_TRANSLUCENT","FX_ADDITIVE_NO_DEPTH","FX_TRANSLUCENT_NO_DEPTH")){
   var pipeline=(RenderPipeline)tt.getField(field).get(null);
   String id="thaumaturge:pipeline/"+field.toLowerCase(java.util.Locale.ROOT);
   check(field+" actual original particle snippet and ID",pipeline.getLocation().toString().equals(id)&&pipeline.getVertexFormat()==DefaultVertexFormat.PARTICLE);
   Object blend=pipeline.getColorTargetState(),depth=pipeline.getDepthStencilState(),defines=pipeline.getShaderDefines();boolean cull=pipeline.isCull();
   IrisBridgeTemplate.reforging$bindKnown(pipeline,main,shadow);
   check(field+" exact actual main and shadow keys",binding(main,pipeline)==ShaderKey.PARTICLES_TRANS&&binding(shadow,pipeline)==ShaderKey.SHADOW_PARTICLES);
   check(field+" original blend depth defines and cull unchanged",blend==pipeline.getColorTargetState()&&depth==pipeline.getDepthStencilState()&&defines==pipeline.getShaderDefines()&&cull==pipeline.isCull());
   var unsupported=RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET).withLocation(Identifier.parse(id)).build();
   IrisBridgeTemplate.reforging$bindKnown(unsupported,main,shadow);
   check(field+" wrong entity vertex format rejected",!main.containsKey(unsupported)&&!shadow.containsKey(unsupported));
   var partial=RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET).withLocation(Identifier.parse(id)).build();
   IrisPipelines.assignPipeline(partial,ShaderKey.ENTITIES_EYES);IrisBridgeTemplate.reforging$bindKnown(partial,main,shadow);
   check(field+" existing main binding retained while shadow filled",binding(main,partial)==ShaderKey.ENTITIES_EYES&&binding(shadow,partial)==ShaderKey.SHADOW_PARTICLES);
   var partialShadow=RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET).withLocation(Identifier.parse(id)).build();
   IrisPipelines.assignPipelineShadow(partialShadow,ShaderKey.SHADOW_ENTITIES_CUTOUT);IrisBridgeTemplate.reforging$bindKnown(partialShadow,main,shadow);
   check(field+" existing shadow binding retained while main filled",binding(shadow,partialShadow)==ShaderKey.SHADOW_ENTITIES_CUTOUT&&binding(main,partialShadow)==ShaderKey.PARTICLES_TRANS);
   actualPipelines.add(Map.of("id",id,"colorTarget",blend.toString(),"depthStencil",depth.toString(),"shaderDefines",defines.toString(),"cull",cull));
  }
  var unknown=RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET).withLocation(Identifier.parse("qa:unknown")).build();
  IrisBridgeTemplate.reforging$bindKnown(unknown,main,shadow);check("unknown pipelines untouched",!main.containsKey(unknown)&&!shadow.containsKey(unknown));
  var wrong=RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET).withLocation(Identifier.parse("geckolib:pipeline/emissive")).build();
  IrisBridgeTemplate.reforging$bindKnown(wrong,main,shadow);check("changed vertex format not guessed",!main.containsKey(wrong)&&!shadow.containsKey(wrong));
  var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS);fixed.accept(writer);byte[] rewritten=writer.toByteArray();
  Files.write(base.resolve("tests/IrisPipelines-transformed.class"),rewritten);
  Class<?> transformed=new ClassLoader(NativeIrisTests.class.getClassLoader()){Class<?> make(){return defineClass(null,rewritten,0,rewritten.length);}}.make();
  Method lookup=Arrays.stream(transformed.getMethods()).filter(m->m.getName().equals("getPipeline")).findFirst().orElseThrow();
  for(String id:List.of("alexsmobs:pipeline/ghost_pickaxe","alexsmobs:pipeline/underminer","geckolib:pipeline/emissive","thaumaturge:pipeline/fx_translucent","thaumaturge:pipeline/fx_additive","thaumaturge:pipeline/fx_additive_alpha_test","thaumaturge:pipeline/fx_additive_no_depth","thaumaturge:pipeline/fx_translucent_no_depth")){
   boolean particle=id.startsWith("thaumaturge:");
   var pipeline=RenderPipeline.builder(particle?RenderPipelines.PARTICLE_SNIPPET:RenderPipelines.ENTITY_SNIPPET).withLocation(Identifier.parse(id)).build();
   var key=(ShaderKey)lookup.invoke(null,null,pipeline);
   check(id+" actual transformed lookup executes",key!=null&&key.getVertexFormat()==(particle?DefaultVertexFormat.PARTICLE:IrisVertexFormats.ENTITY));
  }
  var report=new LinkedHashMap<String,Object>();report.put("status","PASS_NATIVE_API_AND_TRANSFORM");report.put("checks",checks);report.put("testIsolation","Only Iris application bootstrap is replaced by a logger host. Actual MC pipelines, Iris API, ShaderKey selection and pipeline maps execute unchanged.");report.put("liveVisualAcceptance","PENDING");report.put("actualThaumaturgePipelines",actualPipelines);
  Files.writeString(base.resolve("tests/results.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));System.out.println("PASS "+checks.size()+" checks");
 }
}
