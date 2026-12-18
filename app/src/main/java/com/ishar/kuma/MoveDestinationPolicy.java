package com.ishar.kuma;

import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Structural cache hints only. Real ancestry, grants and capability are rechecked through SAF. */
public final class MoveDestinationPolicy {
    private MoveDestinationPolicy(){}
    public static String authority(String value){
        try{URI uri=URI.create(value);return "content".equalsIgnoreCase(uri.getScheme())&&uri.getRawAuthority()!=null?uri.getRawAuthority():"";}catch(Exception e){return "";}
    }
    private static String segment(String value,String kind){
        try{String[] parts=URI.create(value).getRawPath().split("/");for(int i=0;i+1<parts.length;i++)if(kind.equals(parts[i]))return URLDecoder.decode(parts[i+1].replace("+","%2B"),"UTF-8");}catch(Exception ignored){}
        return "";
    }
    public static String documentId(String value){String document=segment(value,"document");return document.isEmpty()?segment(value,"tree"):document;}
    public static boolean sameProvider(String a,String b){String provider=authority(a);return !provider.isEmpty()&&provider.equalsIgnoreCase(authority(b));}
    public static boolean sameDocument(String a,String b){String id=documentId(a);return sameProvider(a,b)&&!id.isEmpty()&&id.equals(documentId(b));}
    /** Tests declared tree binding, not ancestry. Only trusted indexed candidates may use this hint. */
    public static boolean isInsideRoot(String root,String candidate){
        String rootId=documentId(root);return sameProvider(root,candidate)&&!rootId.isEmpty()&&(rootId.equals(segment(candidate,"tree"))||sameDocument(root,candidate));
    }
    public static boolean isCurrentParent(String parent,String candidate){return sameDocument(parent,candidate);}
    public static boolean hasCollision(Collection<String> names,String name){if(names==null||name==null)return false;for(String existing:names)if(existing!=null&&existing.equalsIgnoreCase(name))return true;return false;}
    public static boolean duplicateNames(Collection<String> names){List<String> seen=new ArrayList<>();for(String name:names){if(name==null||hasCollision(seen,name))return true;seen.add(name);}return false;}
    public static boolean eligible(String root,String candidate,String parent,String source,Collection<String> names){return eligible(root,candidate,parent,source,null,names);}
    public static boolean eligible(String root,String candidate,String parent,String source,String filename,Collection<String> names){return sameProvider(root,candidate)&&sameProvider(source,candidate)&&isInsideRoot(root,candidate)&&!isCurrentParent(parent,candidate)&&!hasCollision(names,filename);}
}
