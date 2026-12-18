import net.mehvahdjukaar.amendments.client.ModRenderTypes;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
public class Probe {public static void main(String[]args){
var p=ModRenderTypes.ENTITY_LIT_PIPELINE;
System.out.println("location="+p.getLocation()+" vertex="+p.getVertexShader()+" fragment="+p.getFragmentShader()+" format="+p.getVertexFormat()+" mode="+p.getVertexFormatMode());
System.out.println("color="+p.getColorTargetState()+" depth="+p.getDepthStencilState()+" cull="+p.isCull()+" defines="+p.getShaderDefines()+" stencil="+p.getStencilTest());
System.out.println("main="+ShaderKey.ENTITIES_EYES_TRANS+" shadow="+ShaderKey.SHADOW_ENTITIES_CUTOUT);
}}
