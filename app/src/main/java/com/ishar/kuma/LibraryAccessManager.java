package com.ishar.kuma;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Read-only SAF grant inspection. It never releases, replaces, or upgrades a grant. */
public final class LibraryAccessManager implements AutoCloseable {
    public enum Mode { READ_ONLY, READ_WRITE, ACCESS_UNAVAILABLE }
    public enum Status { READ_ONLY, READ_WRITE, ACCESS_UNAVAILABLE }
    public static final class RootStatus {
        public final String rootUri, identity; public final Status status; public final boolean persisted;
        RootStatus(String u,String i,Status s,boolean p){rootUri=u;identity=i;status=s;persisted=p;}
        public boolean readable(){return status==Status.READ_ONLY||status==Status.READ_WRITE;}
        public boolean writable(){return status==Status.READ_WRITE;}
        public String message(){return status==Status.READ_WRITE?"Read & write":status==Status.READ_ONLY?"Read-only":"Access unavailable";}
    }
    public static final class Grant {
        public final String uri,identity; public final Mode mode;
        Grant(String u,String i,Mode m){uri=u;identity=i;mode=m;}
    }
    public static final class UpgradeResult {
        public final boolean accepted; public final String message,rootUri;
        UpgradeResult(boolean a,String m,String r){accepted=a;message=m;rootUri=r;}
    }
    private final Context context;
    private final ContentResolver resolver;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    public LibraryAccessManager(Context c){if(c==null)throw new IllegalArgumentException("context is required");context=c.getApplicationContext();resolver=context.getContentResolver();}

    public RootStatus inspectRoot(String root){
        if(root==null)return new RootStatus(null,"",Status.ACCESS_UNAVAILABLE,false);
        Uri u=parse(root); if(u==null)return new RootStatus(root,"",Status.ACCESS_UNAVAILABLE,false);
        List<UriPermission> grants;
        try{grants=resolver.getPersistedUriPermissions();}catch(Exception e){return new RootStatus(root,identity(u),Status.ACCESS_UNAVAILABLE,false);}
        Grant g=resolveGrant(u,grants); if(g==null)return new RootStatus(root,identity(u),Status.ACCESS_UNAVAILABLE,false);
        try(Cursor c=resolver.query(documentForRead(u),new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_FLAGS},null,null,null)){
            if(c==null||!c.moveToFirst()||c.isNull(0)||c.isNull(1)||c.isNull(2)||!DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(1))||!docId(u).equals(c.getString(0)))
                return new RootStatus(root,identity(u),Status.ACCESS_UNAVAILABLE,true);
        }catch(Exception e){return new RootStatus(root,identity(u),Status.ACCESS_UNAVAILABLE,true);}
        return new RootStatus(root,identity(u),g.mode==Mode.READ_WRITE?Status.READ_WRITE:Mode.READ_ONLY==g.mode?Status.READ_ONLY:Status.ACCESS_UNAVAILABLE,true);
    }
    public UpgradeResult persistUpgrade(String existingRoot,Uri returned,int returnedFlags){
        if(existingRoot==null||returned==null)return new UpgradeResult(false,"Invalid picker result",null);
        Uri old=parse(existingRoot); if(old==null||!equivalent(old,returned))return new UpgradeResult(false,"Selected folder does not match the existing root",existingRoot);
        boolean read=(returnedFlags&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0;
        boolean write=(returnedFlags&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=0;
        if(!read&&!write)return new UpgradeResult(false,"Picker returned no usable permission",existingRoot);
        try{
            Grant g=resolveGrant(old,resolver.getPersistedUriPermissions());
            if(g==null)return new UpgradeResult(false,"Permission was not persisted; try again",existingRoot);
            RootStatus checked=inspectRoot(existingRoot);
            if(!checked.readable())return new UpgradeResult(false,"Persisted permission could not be verified",existingRoot);
            if(write&&!checked.writable())return new UpgradeResult(false,"Picker returned write access, but persisted access is read-only or not verified",existingRoot);
            if(!write&&g.mode!=Mode.READ_ONLY&&g.mode!=Mode.READ_WRITE)return new UpgradeResult(false,"Persisted permission could not be verified",existingRoot);
            return new UpgradeResult(true,checked.writable()?"Read & write access verified; provider-specific action support is checked separately":"Android retained read-only access. This provider/location may not permit file changes",existingRoot);
        }catch(Exception e){return new UpgradeResult(false,"Persisted permission could not be verified",existingRoot);}
    }
    public Future<List<RootStatus>> inspectAsync(List<String> roots){final List<String> copy=roots==null?Collections.<String>emptyList():new ArrayList<>(roots);return worker.submit(()->inspect(copy));}
    public List<RootStatus> inspect(List<String> roots){List<RootStatus> out=new ArrayList<>();for(String r:safe(roots))out.add(inspectRoot(r));return out;}
    public Grant grantFor(Uri target,List<UriPermission> grants){return resolveGrant(target,grants);}
    /** Bit flags already persisted for this exact logical tree, across URI aliases. */
    public int persistedModeFlags(Uri target){
        if(target==null)return 0;int flags=0;
        for(UriPermission permission:resolver.getPersistedUriPermissions()){
            if(permission==null||permission.getUri()==null||!equivalent(target,permission.getUri()))continue;
            if(permission.isReadPermission())flags|=Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if(permission.isWritePermission())flags|=Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        return flags;
    }
    /** Use the actual persisted tree spelling for I/O; logical video identity stays unchanged. */
    public Uri documentForRead(Uri target){return documentFor(target,false);}
    public Uri documentForWrite(Uri target){return documentFor(target,true);}
    private Uri documentFor(Uri target,boolean write){
        if(target==null)return null;String id=docId(target);if(id==null)return null;
        for(UriPermission p:resolver.getPersistedUriPermissions()){
            if(p==null||!(write?p.isWritePermission():p.isReadPermission())||!providerMatches(target,p.getUri()))continue;
            if(!equivalent(target,p.getUri())&&!isDescendant(p.getUri(),target))continue;
            try{return DocumentsContract.isTreeUri(p.getUri())?DocumentsContract.buildDocumentUriUsingTree(p.getUri(),id):asDocument(p.getUri());}catch(Exception ignored){}
        }return null;
    }

    public static String identity(String value){return SafDocumentIdentity.identity(value);}
    public static String identity(Uri uri){return SafDocumentIdentity.identity(uri==null?null:uri.toString());}
    public static boolean equivalent(Uri a,Uri b){String x=identity(a),y=identity(b);return !x.isEmpty()&&x.equals(y);}
    public static boolean equivalent(String a,String b){return equivalent(parse(a),parse(b));}
    public static boolean providerMatches(Uri a,Uri b){return a!=null&&b!=null&&a.getAuthority()!=null&&a.getAuthority().equals(b.getAuthority());}

    /** Static policy is deliberately conservative: ancestry requires a ContentResolver. */
    public static boolean selectedScope(Uri target,List<String> roots){if(target==null||roots==null)return false;for(String r:roots)if(equivalent(target,parse(r)))return true;return false;}
    private Grant resolveGrant(Uri target,List<UriPermission> grants){
        if(target==null||grants==null)return null;UriPermission readable=null,writable=null;
        for(UriPermission p:grants){if(p==null||p.getUri()==null||!providerMatches(target,p.getUri()))continue;if(!equivalent(target,p.getUri())&&!isDescendant(p.getUri(),target))continue;if(p.isReadPermission())readable=p;if(p.isWritePermission())writable=p;}
        int rank=SafDocumentIdentity.grantRank(readable!=null,writable!=null);if(rank==0)return null;UriPermission best=rank==2?writable:readable;return new Grant(best.getUri().toString(),identity(best.getUri()),rank==2?Mode.READ_WRITE:Mode.READ_ONLY);
    }
    private boolean isDescendant(Uri root,Uri child){
        try{Uri r=asDocument(root),c=asDocument(child);if(r==null||c==null)return false;
            if(android.os.Build.VERSION.SDK_INT>=29)return DocumentsContract.isChildDocument(resolver,r,c);
            Uri bounded=DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getDocumentId(c));
            try(Cursor q=resolver.query(bounded,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){return q!=null&&q.moveToFirst()&&DocumentsContract.getDocumentId(c).equals(q.getString(0));}
        }catch(Exception e){return false;}
    }
    private static Uri parse(String s){try{return s==null?null:Uri.parse(s);}catch(Exception e){return null;}}
    private static Uri asDocument(Uri u){try{DocumentsContract.getDocumentId(u);return u;}catch(Exception e){try{return DocumentsContract.buildDocumentUriUsingTree(u,DocumentsContract.getTreeDocumentId(u));}catch(Exception x){return null;}}}
    private static String docId(Uri u){try{return DocumentsContract.isTreeUri(u)?(u.getPath()!=null&&u.getPath().contains("/document/")?DocumentsContract.getDocumentId(u):DocumentsContract.getTreeDocumentId(u)):DocumentsContract.getDocumentId(u);}catch(Exception e){return null;}}
    private static List<String> safe(List<String> x){return x==null?Collections.<String>emptyList():x;}
    public static final class Policy{
        private Policy(){}
        public enum ReturnedMode { INVALID, READ_ONLY, READ_WRITE }
        public static ReturnedMode returnedMode(boolean resultOk,boolean read,boolean write){
            if(!resultOk||!read)return ReturnedMode.INVALID;
            return write?ReturnedMode.READ_WRITE:ReturnedMode.READ_ONLY;
        }
        public static int newlyPersistedFlags(int requestedFlags,int previousFlags){return requestedFlags&~previousFlags;}
        public static boolean selectedScope(String target,List<String> roots){return SafDocumentIdentity.selectedEquivalent(target,roots);}
        public static String identity(String uri){return SafDocumentIdentity.identity(uri);}
        public static boolean equivalent(String a,String b){return SafDocumentIdentity.equivalent(a,b);}
    }
    @Override public void close(){worker.shutdownNow();}
}
