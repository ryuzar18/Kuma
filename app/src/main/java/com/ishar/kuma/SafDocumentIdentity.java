package com.ishar.kuma;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Logical SAF identity only. Opaque IDs never establish descendant authorization. */
public final class SafDocumentIdentity {
    private SafDocumentIdentity(){}
    public static String identity(String value){
        if(value==null)return "";
        try{
            URI u=URI.create(value);if(!"content".equals(u.getScheme())||u.getAuthority()==null||u.getAuthority().isEmpty())return "";
            String[] p=u.getRawPath().split("/",-1);String raw=null;
            if(p.length==3&&"tree".equals(p[1]))raw=p[2];
            else if(p.length==5&&"tree".equals(p[1])&&"document".equals(p[3]))raw=p[4];
            else if(p.length==3&&"document".equals(p[1]))raw=p[2];
            if(raw==null||raw.isEmpty())return "";
            // URLDecoder is form-oriented; escape literal plus before decoding a URI path segment.
            String id=URLDecoder.decode(raw.replace("+","%2B"),StandardCharsets.UTF_8.name());
            return id.isEmpty()?"":u.getAuthority()+"|"+id;
        }catch(Exception e){return "";}
    }
    public static boolean equivalent(String a,String b){String id=identity(a);return !id.isEmpty()&&id.equals(identity(b));}
    public static boolean selectedEquivalent(String target,List<String> roots){if(roots!=null)for(String root:roots)if(equivalent(target,root))return true;return false;}
    /** A persisted write bit alone is not a readable library root. */
    public static int grantRank(boolean read,boolean write){return !read?0:write?2:1;}
}
