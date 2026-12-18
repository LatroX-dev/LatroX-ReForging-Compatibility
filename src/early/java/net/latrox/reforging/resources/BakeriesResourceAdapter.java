package net.latrox.reforging.resources;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Own JDK-only reference edits; never bundles upstream JSON, geometry or textures. */
public final class BakeriesResourceAdapter {
    public static final Map<String,String> MODEL_SHA=Map.ofEntries(
        Map.entry("bakeries:block/bread_basket","a24b5d25c7cd971de664862858884da6949a8940e5e7a2df42cf3f60b978ded1"),
        Map.entry("bakeries:block/bread_basket_fill","2bb2f26026f310208b9c84d0e6f78178e989a5d069cf485d9735dfb7470f05e6"),
        Map.entry("bakeries:block/bread_rack_all","58ecf4bcc45638d1db6d8f953e0d6d3feee211372280593d8b7c64c42b04198c"),
        Map.entry("bakeries:block/bread_rack_left","5abf329bbe40941f4511ac32b0cc5a572147f36d69362bdc42cd2c09aa34e120"),
        Map.entry("bakeries:block/bread_rack_right","1049c0a37e9bca2bca575d65e398e12637140f2fefe59e46bae28dd3b12ee968"),
        Map.entry("bakeries:block/toaster","5dbc4f43c8443c06a7276e482beaf7637a2e8b9485d174bf4639c7786c0b11ab"),
        Map.entry("bakeries:block/toaster_lit","f6e4ddbf2c8319d80872ed6bf81c34e5d73a248f5117b43acb22b2c8e18fcc1c"),
        Map.entry("bakeries:item/country_bread_dough","c98cfdaa481e769c5d8d4f79eed2dc73fed270bdbb198fc437e2bcf3567cc397"),
        Map.entry("bakeries:item/oven","6e49d9c124413a4d28d8ffe32bee464f0576b494d482485952b9fc0ca9167539"));
    public static final Map<String,String> BLOCKSTATE_SHA=Map.ofEntries(
        Map.entry("bakeries:coffee_plant","d48f2fac16fa145689c5062ea34c6d9511e4f2bf3bd1e82b00f058b8e1b5ebd4"),
        Map.entry("bakeries:milk_tank","8ed18d7ca7dbb36cce51a842dc500c938b617c14e9bcd998f8a241ad60f7ae82"),
        Map.entry("bakeries:taro","de845eeca5925025a3850ae597e4a6c01dc4fecbf3d0e1c05c3c14460aae55e5"),
        Map.entry("bakeries:yeast_tank","36a25df8ac1dc18f09754ed2bb1b4f067b6b9acc9b88fd20b81e97e25f3d89f6"));

    public static Reader model(Reader reader,String id)throws IOException {
        String expected=MODEL_SHA.get(id);
        if(expected==null)return reader;
        String text=read(reader);
        // Higher-priority resource packs and future originals remain untouched.
        if(!hash(text).equals(expected))return new StringReader(text);
        String key=id.startsWith("bakeries:item/")?"particle":"missing";
        return new StringReader(insert(text,"textures","\""+key+"\":\"#0\",",true));
    }

    public static Reader blockstate(Reader reader,String id)throws IOException {
        String expected=BLOCKSTATE_SHA.get(id);
        if(expected==null)return reader;
        String text=read(reader);
        if(!hash(text).equals(expected))return new StringReader(text);
        String additions;
        if(id.equals("bakeries:yeast_tank")) {
            additions="\"yeast=0\":{\"model\":\"bakeries:block/fermentation_tank\"},";
        } else if(id.equals("bakeries:milk_tank")) {
            additions="\"milk=0,salt=true\":{\"model\":\"bakeries:block/fermentation_tank\"},"
                +"\"milk=0,salt=false\":{\"model\":\"bakeries:block/fermentation_tank\"},";
            for(int level=1;level<=2;level++) additions+="\"milk="+level+",salt=true\":"+flatObject(text,"milk="+level+",salt=false")+",";
        } else {
            int mature=id.equals("bakeries:taro")?3:2;
            String value=flatObject(text,"age="+mature);
            StringBuilder b=new StringBuilder();
            for(int age=mature+1;age<8;age++)b.append("\"age=").append(age).append("\":").append(value).append(',');
            additions=b.toString();
        }
        return new StringReader(insert(text,"variants",additions,false));
    }

    private static String flatObject(String text,String property)throws IOException {
        // The exact reviewed variant values are single model references without nested objects.
        Matcher m=Pattern.compile("\""+Pattern.quote(property)+"\"\\s*:\\s*(\\{[^{}]*\\})").matcher(text);
        if(!m.find())throw new IOException("Reviewed Bakeries variant absent: "+property);
        String object=m.group(1);
        if(m.find())throw new IOException("Reviewed Bakeries variant repeated: "+property);
        return object;
    }

    private static String insert(String text,String property,String members,boolean create)throws IOException {
        Matcher m=Pattern.compile("\""+Pattern.quote(property)+"\"\\s*:\\s*\\{").matcher(text);
        if(m.find()) {
            int end=m.end();
            if(m.find())throw new IOException("Reviewed Bakeries object repeated: "+property);
            return text.substring(0,end)+members+text.substring(end);
        }
        if(!create)throw new IOException("Reviewed Bakeries object absent: "+property);
        int root=text.indexOf('{');
        if(root<0)throw new IOException("Reviewed Bakeries root absent");
        String value="\""+property+"\":{"+members.substring(0,members.length()-1)+"},";
        return text.substring(0,root+1)+value+text.substring(root+1);
    }
    private static String read(Reader reader)throws IOException {StringWriter w=new StringWriter();reader.transferTo(w);return w.toString();}
    private static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
