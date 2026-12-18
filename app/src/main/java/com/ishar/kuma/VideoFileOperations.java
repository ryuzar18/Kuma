package com.ishar.kuma;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;

/**
 * Asynchronous, SAF-only file operations for library videos.
 *
 * <p>This class does not own an executor lifecycle: callers may use the Future-returning
 * methods with the supplied {@link #executor()}, or use the callback overloads with an
 * executor they own. Callers remain responsible for confirmation, DB invalidation and
 * serialising bulk work. No operation falls back to copy/delete.</p>
 */
public final class VideoFileOperations implements AutoCloseable {
    private static final String PREFS = "library_roots";
    private static final String ROOTS_KEY = "uris";
    private final Context context;
    private final ExecutorService worker = Executors.newFixedThreadPool(4);
    private final LibraryAccessManager accessManager;

    public VideoFileOperations(Context context) {
        if (context == null) throw new IllegalArgumentException("context is required");
        this.context = context.getApplicationContext();
        this.accessManager = new LibraryAccessManager(this.context);
    }

    /** A caller-owned worker suitable for the Future-returning helpers. */
    public Executor executor() { return worker; }

    /** Reads the same selected roots used by VideoRepository. */
    public List<String> libraryRoots() {
        Set<String> values = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(ROOTS_KEY, Collections.<String>emptySet());
        return new ArrayList<>(values == null ? Collections.<String>emptySet() : values);
    }

    public Future<Capabilities> capabilities(Uri uri, List<String> rootUris) {
        return worker.submit(() -> inspectCapabilities(uri, rootsOrPrefs(rootUris)));
    }

    public Future<OperationResult> readDetails(LibraryRules.VideoEntry video, List<String> rootUris) {
        return worker.submit(() -> doDetails(video, rootsOrPrefs(rootUris)));
    }

    /** Alias used by library callers; metadata work is still performed off the caller thread. */
    public Future<OperationResult> details(LibraryRules.VideoEntry video, List<String> rootUris) {
        return readDetails(video, rootUris);
    }

    public Future<OperationResult> rename(LibraryRules.VideoEntry video, String newName, List<String> rootUris) {
        return worker.submit(() -> doRename(video, newName, rootsOrPrefs(rootUris)));
    }

    public Future<OperationResult> delete(LibraryRules.VideoEntry video, List<String> rootUris) {
        return worker.submit(() -> doDelete(video, rootsOrPrefs(rootUris)));
    }

    public Future<OperationResult> move(LibraryRules.VideoEntry video, Uri destinationFolder, List<String> rootUris) {
        return worker.submit(() -> doMove(video, destinationFolder, rootsOrPrefs(rootUris)));
    }

    /** Bounded, read-only validation used by the native destination chooser before confirmation. */
    public Future<MovePreflight> preflightMove(List<LibraryRules.VideoEntry> videos, Uri destinationFolder, List<String> rootUris) {
        final List<LibraryRules.VideoEntry> copy = videos == null ? Collections.<LibraryRules.VideoEntry>emptyList() : new ArrayList<>(videos);
        return worker.submit(() -> inspectMovePreflight(copy, destinationFolder, rootsOrPrefs(rootUris)));
    }

    public static final class MovePreflight {
        public final boolean eligible;
        public final String message; public final ErrorCode errorCode; public final List<String> accessRoots;
        public final List<String> collisions;
        MovePreflight(boolean ok, String text, List<String> names) { this(ok,text,names,Collections.<String>emptyList()); }
        MovePreflight(boolean ok, String text, List<String> names, List<String> roots) {
            eligible = ok; message = text; errorCode=ok?ErrorCode.NONE:classifyPreflight(text); accessRoots=Collections.unmodifiableList(new ArrayList<>(roots == null ? Collections.<String>emptyList() : roots));
            collisions = Collections.unmodifiableList(new ArrayList<>(names == null ? Collections.<String>emptyList() : names));
        }
    }

    public interface Callback<T> { void onComplete(T result); }
    public void readDetails(LibraryRules.VideoEntry v, List<String> roots, Executor e, Callback<OperationResult> c) { e.execute(() -> c.onComplete(safely(() -> doDetails(v, rootsOrPrefs(roots))))); }
    public void rename(LibraryRules.VideoEntry v, String n, List<String> roots, Executor e, Callback<OperationResult> c) { e.execute(() -> c.onComplete(safely(() -> doRename(v, n, rootsOrPrefs(roots))))); }
    public void delete(LibraryRules.VideoEntry v, List<String> roots, Executor e, Callback<OperationResult> c) { e.execute(() -> c.onComplete(safely(() -> doDelete(v, rootsOrPrefs(roots))))); }
    public void move(LibraryRules.VideoEntry v, Uri d, List<String> roots, Executor e, Callback<OperationResult> c) { e.execute(() -> c.onComplete(safely(() -> doMove(v, d, rootsOrPrefs(roots))))); }

    private OperationResult doDetails(LibraryRules.VideoEntry video, List<String> roots) {
        Uri source = sourceUri(video);
        String guard = guardSource(video, source, roots);
        if (guard != null) return failure(source, guard);
        ContentResolver cr = context.getContentResolver();
        String name = video.name;
        long size = -1, modified = 0;
        int flags = 0;
        try (Cursor c = cr.query(source, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_FLAGS}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = value(c, 0, name); if (!c.isNull(1)) size = c.getLong(1); if (!c.isNull(2)) modified = c.getLong(2); if (!c.isNull(3)) flags = c.getInt(3);
            }
        } catch (Exception e) { return failure(source, "Details unavailable: " + message(e)); }
        long duration = -1; int width = -1, height = -1;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, source);
            duration = parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            width = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            height = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        } catch (Exception ignored) { /* Providers may not expose retriever access; cursor details remain useful. */ }
        finally { try { retriever.release(); } catch (Exception ignored) { } }
        Details d = new Details(name, size, modified, duration, width, height, flags);
        return new OperationResult(source.toString(), source.toString(), name, parents(video, source), true, "Details loaded", d);
    }

    private OperationResult doRename(LibraryRules.VideoEntry video, String newName, List<String> roots) {
        Uri source = sourceUri(video); String guard = guardSource(video, source, roots);
        String invalid = Policy.validateRename(newName);
        if (invalid != null) return failure(source, invalid);
        if (guard != null) return failure(source, guard);
        if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots);
        String typeGuard=fileMutationGuard(source,video.name);if(typeGuard!=null)return failure(source,typeGuard,typeGuard.startsWith("Provider")?ErrorCode.PROVIDER_FAILURE:ErrorCode.INVALID,roots);
        String writeGuard = writeGuard(source, roots);
        if (writeGuard != null) return failure(source, writeGuard);
        Capabilities caps = inspectCapabilities(source, roots);
        if (!caps.inScope) return failure(source, "Source is outside selected folders");
        if (caps.message.startsWith("Provider capability query failed")) return failure(source, caps.message, ErrorCode.PROVIDER_FAILURE, roots);
        if (!caps.canRename) return failure(source, "This provider does not support rename",ErrorCode.UNSUPPORTED,Collections.emptyList());
        String collision = checkNameCollision(parentUri(video, source), newName, source);
        if (collision != null) return failure(source, collision);
        try {
            if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots);
            Uri parent=parentUri(video,source);
            Uri actual = DocumentsContract.renameDocument(context.getContentResolver(), requiredWriteDocument(source), newName);
            if (actual == null) return ambiguousMutation(source, "Rename outcome is ambiguous; refresh the source folder before retrying", parents(video,source), roots);
            actual = canonicalizeReturned(actual, parent, roots);
            if (actual == null) return ambiguousMutation(source, "Rename outcome is unconfirmed; provider returned an invalid URI. Check the source folder", parents(video,source), roots);
            String actualName=returnedVideoName(actual);
            boolean inScope=isInRoots(actual,roots)&&isInRoots(parent,roots);
            boolean inParent=listedAsDirectChild(parent,actual,newName);
            boolean oldIdentityGone=sameDocumentIdentity(actual,source)||isAbsentFromCompleteListing(parent,source);
            if(!Policy.confirmReturnedDocument(newName,actualName,actualName==null,inScope,inParent)||!oldIdentityGone)
                return ambiguousMutation(source,"Rename outcome is unconfirmed; the provider could not verify the returned file and source folder. Refresh before retrying",parents(video,source),roots);
            return new OperationResult(source.toString(), actual.toString(), newName, parents(video, actual), true, "Renamed", null);
        } catch (Exception e) { return ambiguousMutation(source, "Rename outcome is unconfirmed; check the folder before retrying: " + message(e), parents(video,source), roots); }
    }

    private OperationResult doDelete(LibraryRules.VideoEntry video, List<String> roots) {
        Uri source = sourceUri(video); String guard = guardSource(video, source, roots);
        if (guard != null) return failure(source, guard);
        if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots);
        String typeGuard=fileMutationGuard(source,video.name);if(typeGuard!=null)return failure(source,typeGuard,typeGuard.startsWith("Provider")?ErrorCode.PROVIDER_FAILURE:ErrorCode.INVALID,roots);
        String writeGuard = writeGuard(source, roots);
        if (writeGuard != null) return failure(source, writeGuard);
        Capabilities caps = inspectCapabilities(source, roots);
        if (caps.message.startsWith("Provider capability query failed")) return failure(source, caps.message, ErrorCode.PROVIDER_FAILURE, roots);
        if (!caps.canDelete) return failure(source, "This provider does not support delete",ErrorCode.UNSUPPORTED,Collections.emptyList());
        try { if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots); if(!DocumentsContract.deleteDocument(context.getContentResolver(),requiredWriteDocument(source)))return failure(source,"Deletion outcome is unconfirmed; check the source folder before retrying",ErrorCode.AMBIGUOUS,roots); return new OperationResult(source.toString(), null, video.name, parents(video, source), true, "Deleted", null); }
        catch (Exception e) { return failure(source, "Delete outcome is unconfirmed; check the source folder before retrying: " + message(e),ErrorCode.AMBIGUOUS,roots); }
    }

    private OperationResult doMove(LibraryRules.VideoEntry video, Uri destination, List<String> roots) {
        Uri source = sourceUri(video); String guard = guardSource(video, source, roots);
        Uri dest = asDocumentUri(destination);
        if (guard != null) return failure(source, guard);
        if (dest == null) return failure(source, "Choose a destination folder");
        if (!sameProvider(source, dest)) return failure(source, "Move requires the same document provider");
        if (!isInRoots(dest, roots)) return failure(source, "Destination is outside selected folders");
        if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots);
        String typeGuard=fileMutationGuard(source,video.name);if(typeGuard!=null)return failure(source,typeGuard,typeGuard.startsWith("Provider")?ErrorCode.PROVIDER_FAILURE:ErrorCode.INVALID,roots);
        String writeGuard = writeGuard(source, roots);
        if (writeGuard != null) return failure(source, writeGuard);
        String destinationGuard = destinationWriteGuard(dest, roots);
        if (destinationGuard != null) return failure(source,destinationGuard,classify(destinationGuard),rootsFor(dest,roots));
        if (sameDocumentIdentity(parentUri(video, source), dest)) return failure(source, "Destination is already the current folder");
        String destinationName = currentName(source);
        if(destinationName==null||!destinationName.equals(video.name))return failure(source,"The file changed since selection; let the library update before trying again");
        Capabilities targetCaps=inspectCapabilities(dest,roots);
        if(targetCaps.message.startsWith("Provider capability query failed"))return failure(source,targetCaps.message,ErrorCode.PROVIDER_FAILURE,Collections.emptyList());
        if((targetCaps.flags&DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)==0)return failure(source,"Destination provider does not support adding files",ErrorCode.UNSUPPORTED,Collections.emptyList());
        String collision = checkNameCollision(dest, destinationName, source);
        if (collision != null) return failure(source, collision);
        Capabilities caps = inspectCapabilities(source, roots);
        if (caps.message.startsWith("Provider capability query failed")) return failure(source, caps.message, ErrorCode.PROVIDER_FAILURE, roots);
        if (!caps.canMove) return failure(source, "This provider does not support safe move");
        try {
            if (Thread.currentThread().isInterrupted()) return failure(source, "Operation canceled", ErrorCode.AMBIGUOUS, roots);
            Uri sourceParent=parentUri(video,source);
            Uri actual = DocumentsContract.moveDocument(context.getContentResolver(), requiredWriteDocument(source), requiredWriteDocument(sourceParent), requiredWriteDocument(dest));
            if (actual == null) return ambiguousMutation(source, "Move outcome is ambiguous; check both folders before retrying", mutationParents(video,source,dest), roots);
            actual = canonicalizeReturned(actual, dest, roots);
            if (actual == null) return ambiguousMutation(source, "Move outcome is unconfirmed; provider returned an invalid URI. Check both folders before retrying", mutationParents(video,source,dest), roots);
            String actualName=returnedVideoName(actual);
            boolean inScope=isInRoots(actual,roots)&&isInRoots(dest,roots);
            boolean inDestination=listedAsDirectChild(dest,actual,video.name);
            boolean sourceStillPresent=!isAbsentFromCompleteListing(sourceParent,source);
            if(!Policy.confirmMoveOutcome(video.name,actualName,actualName==null,inScope,inDestination,sourceStillPresent))
                return ambiguousMutation(source,"Move outcome is unconfirmed; the provider could not prove the returned file and both parent listings. Refresh before retrying",mutationParents(video,source,dest),roots);
            List<String> changed = parents(video, source);
            if (!changed.contains(dest.toString())) changed.add(dest.toString());
            return new OperationResult(source.toString(), actual.toString(), video.name, changed, true, "Moved", null);
        } catch (Exception e) { return ambiguousMutation(source, "Move outcome is unconfirmed; check both folders before retrying: " + message(e), mutationParents(video,source,dest), roots); }
    }

    private MovePreflight inspectMovePreflight(List<LibraryRules.VideoEntry> videos, Uri destination, List<String> roots) {
        Uri dest = asDocumentUri(destination);
        if (dest == null) return new MovePreflight(false, "Choose a destination folder", Collections.<String>emptyList(), roots);
        if (!sameProviderWithAll(videos, dest)) return new MovePreflight(false, "Move requires the same document provider", Collections.<String>emptyList(), roots);
        if (!isInRoots(dest, roots)) return new MovePreflight(false,hasSelectedBinding(dest,roots)?"Destination access unavailable; selected scope could not be verified":"Destination is outside selected folders",Collections.emptyList(),rootsFor(dest,roots));
        if (!isDirectory(dest)) return new MovePreflight(false,"Provider could not verify destination folder type; no files were moved",Collections.emptyList(),Collections.emptyList());
        String grant = destinationWriteGuard(dest, roots);
        if (grant != null) return new MovePreflight(false,grant,Collections.emptyList(),rootsFor(dest,roots));
        Capabilities caps = inspectCapabilities(dest, roots);
        if(caps.message.startsWith("Provider capability query failed"))return new MovePreflight(false,caps.message,Collections.emptyList(),Collections.emptyList());
        if ((caps.flags&DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)==0) return new MovePreflight(false, "Destination does not support adding files", Collections.<String>emptyList(), roots);
        List<String> incoming=new ArrayList<>();for(LibraryRules.VideoEntry video:videos)incoming.add(video.name);
        if(MoveDestinationPolicy.duplicateNames(incoming))return new MovePreflight(false,"Selected files contain matching names; rename one or move separately",Collections.emptyList(), roots);
        List<String> existing;
        try{existing=completeChildNames(dest);}catch(Exception e){return new MovePreflight(false,"Cannot verify destination contents; cached data or an incomplete provider listing cannot prove a move safe",Collections.emptyList(), roots);}
        Set<String> parents = new java.util.LinkedHashSet<>();
        for (LibraryRules.VideoEntry v : videos) {
            if(Thread.currentThread().isInterrupted())return new MovePreflight(false,"Destination check canceled",Collections.emptyList(), roots);
            Uri source = sourceUri(v), parent = parentUri(v, source);
            if (source == null || parent == null || !isInRoots(source, roots) || !isInRoots(parent, roots))
                return new MovePreflight(false, "One selected source is outside selected folders", Collections.<String>emptyList(), roots);
            String sourceGrant = writeGuard(source, roots);
            if (sourceGrant != null) return new MovePreflight(false,sourceGrant,Collections.emptyList(),rootsFor(source,roots));
            Capabilities sourceCaps = inspectCapabilities(source, roots);
            String typeGuard=fileMutationGuard(source,v.name);if(typeGuard!=null)return new MovePreflight(false,typeGuard,Collections.emptyList(),Collections.emptyList());
            if(sourceCaps.message.startsWith("Provider capability query failed"))return new MovePreflight(false,sourceCaps.message,Collections.emptyList(),Collections.emptyList());
            if (!sourceCaps.canMove) return new MovePreflight(false, "A selected source provider does not support native Move", Collections.<String>emptyList(), roots);
            if (sameDocumentIdentity(parent, dest)) return new MovePreflight(false, "Destination is a current source folder", Collections.<String>emptyList(), roots);
            if(!v.name.equals(currentName(source)))return new MovePreflight(false,"A selected file changed since selection; let the library update before trying again",Collections.emptyList(), roots);
            if(MoveDestinationPolicy.hasCollision(existing,v.name)&&parents.size()<12)parents.add(v.name+": a matching name already exists");
        }
        if (!parents.isEmpty()) return new MovePreflight(false, "Destination has name collisions", new ArrayList<>(parents), roots);
        return new MovePreflight(true, "Destination is ready", Collections.<String>emptyList(), roots);
    }
    private Uri requiredWriteDocument(Uri source){Uri actual=accessManager.documentForWrite(source);if(actual==null)throw new SecurityException("Persisted write access changed");return actual;}
    private String fileMutationGuard(Uri source,String expectedName){
        if(Thread.currentThread().isInterrupted())return "Provider check canceled";
        try(Cursor c=context.getContentResolver().query(source,new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c==null||!c.moveToFirst()||c.isNull(0)||c.isNull(1))return "Provider could not verify file type/name; no mutation was attempted";
            if(DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(0)))return "Directories cannot be mutated as videos";
            if(!expectedName.equals(c.getString(1))||!LibraryRules.isVideoName(c.getString(1)))return "File changed since selection; let the library update before trying again";
            return null;
        }catch(Exception e){return "Provider could not verify file type/name; no mutation was attempted";}
    }
    private String currentName(Uri source){try(Cursor c=context.getContentResolver().query(source,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){return c!=null&&c.moveToFirst()&&!c.isNull(0)?c.getString(0):null;}catch(Exception e){return null;}}
    private List<String> completeChildNames(Uri parent)throws Exception{
        List<String> names=new ArrayList<>();Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent));
        try(Cursor c=context.getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c==null||incomplete(c))throw new IllegalStateException("Incomplete listing");
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted()||names.size()>=100000||c.isNull(0))throw new IllegalStateException("Incomplete listing");
                names.add(c.getString(0));
            }
            if(incomplete(c))throw new IllegalStateException("Incomplete listing");
        }return names;
    }
    private boolean incomplete(Cursor cursor){Bundle extra=cursor.getExtras();return extra!=null&&(extra.getBoolean(DocumentsContract.EXTRA_LOADING,false)||extra.containsKey(DocumentsContract.EXTRA_ERROR));}
    private String returnedVideoName(Uri document){
        if(document==null)return null;
        try(Cursor c=context.getContentResolver().query(document,new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c==null||!c.moveToFirst()||c.isNull(0)||c.isNull(1)||DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(0))||c.moveToNext())return null;
            return c.getString(1);
        }catch(Exception e){return null;}
    }
    private boolean listedAsDirectChild(Uri parent,Uri child,String expectedName){
        if(parent==null||child==null||expectedName==null)return false;
        try{
            String expectedId=DocumentsContract.getDocumentId(asDocumentUri(child));
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent));
            try(Cursor c=context.getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
                if(c==null||incomplete(c))return false;boolean found=false;int examined=0;
                while(c.moveToNext()){
                    if(Thread.currentThread().isInterrupted()||++examined>100000||c.isNull(0)||c.isNull(1)||c.isNull(2))return false;
                    if(expectedId.equals(c.getString(0))){if(found||!expectedName.equals(c.getString(1))||DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))return false;found=true;}
                }
                return found&&!incomplete(c);
            }
        }catch(Exception e){return false;}
    }
    private boolean isAbsentFromCompleteListing(Uri parent,Uri child){
        if(parent==null||child==null)return false;
        try{
            String expectedId=DocumentsContract.getDocumentId(asDocumentUri(child));
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent));
            try(Cursor c=context.getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){
                if(c==null||incomplete(c))return false;int examined=0;
                while(c.moveToNext()){
                    if(Thread.currentThread().isInterrupted()||++examined>100000||c.isNull(0))return false;
                    if(expectedId.equals(c.getString(0)))return false;
                }
                return !incomplete(c);
            }
        }catch(Exception e){return false;}
    }
    private List<String> mutationParents(LibraryRules.VideoEntry video,Uri source,Uri destination){
        java.util.LinkedHashSet<String> result=new java.util.LinkedHashSet<>(parents(video,source));
        if(destination!=null)result.add(destination.toString());
        return new ArrayList<>(result);
    }
    private boolean sameProviderWithAll(List<LibraryRules.VideoEntry> videos, Uri dest) {
        if (videos == null || videos.isEmpty()) return false;
        for (LibraryRules.VideoEntry v : videos) if (!sameProvider(sourceUri(v), dest)) return false;
        return true;
    }

    private Capabilities inspectCapabilities(Uri uri, List<String> roots) {
        Uri doc = asDocumentUri(uri); if (doc == null) return new Capabilities(false, false, false, false, 0, "Invalid document URI");
        if (!isInRoots(doc, roots)) return new Capabilities(false, false, false, false, 0, "Outside selected folders");
        try (Cursor c = context.getContentResolver().query(doc, new String[]{DocumentsContract.Document.COLUMN_FLAGS}, null, null, null)) {
            if (c == null || !c.moveToFirst() || c.isNull(0)) return new Capabilities(true, false, false, false, 0, "Provider capability query failed: flags unavailable");
            int flags = c.getInt(0); return new Capabilities(true, (flags & DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0, (flags & DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0, (flags & DocumentsContract.Document.FLAG_SUPPORTS_MOVE) != 0, flags, "Capabilities loaded");
        } catch (Exception e) { return new Capabilities(true, false, false, false, 0, "Provider capability query failed: " + message(e)); }
    }

    /** Pure rename policy, suitable for ordinary JVM unit tests. */
    public static final class Policy {
        private Policy() { }
        public static String validateRename(String name) {
            if (name == null || name.trim().isEmpty()) return "Name cannot be empty";
            if (!name.equals(name.trim())) return "Name cannot start or end with whitespace";
            if (name.equals(".") || name.equals("..") || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) return "Name cannot contain path separators";
            if (name.indexOf('\0') >= 0) return "Name contains an invalid character";
            return null;
        }
        public static boolean confirmReturnedDocument(String expectedName,String actualName,boolean isDirectory,boolean inSelectedScope,boolean inExpectedParent) {
            return expectedName!=null&&expectedName.equals(actualName)&&LibraryRules.isVideoName(actualName)&&!isDirectory&&inSelectedScope&&inExpectedParent;
        }
        public static boolean confirmMoveOutcome(String expectedName,String actualName,boolean isDirectory,boolean inSelectedScope,boolean inDestination,boolean sourceStillPresent) {
            return confirmReturnedDocument(expectedName,actualName,isDirectory,inSelectedScope,inDestination)&&!sourceStillPresent;
        }
    }

    public static final class Capabilities {
        public final boolean inScope, canRename, canDelete, canMove; public final int flags; public final String message;
        Capabilities(boolean scope, boolean rename, boolean delete, boolean move, int flags, String message) { inScope=scope; canRename=rename; canDelete=delete; canMove=move; this.flags=flags; this.message=message; }
    }
    public static final class Details {
        public final String name; public final long sizeBytes, lastModified, durationMs; public final int width, height, flags;
        Details(String n,long s,long m,long d,int w,int h,int f) { name=n; sizeBytes=s; lastModified=m; durationMs=d; width=w; height=h; flags=f; }
    }
    public enum ErrorCode { NONE, READ_ONLY, ACCESS_UNAVAILABLE, UNSUPPORTED, COLLISION, PROVIDER_FAILURE, AMBIGUOUS, OUT_OF_SCOPE, INVALID }
    public static final class OperationResult {
        public final String oldUri, newUri, newName; public final List<String> affectedParents; public final boolean success; public final String message; public final Details details;
        public final ErrorCode errorCode; public final List<String> reauthRoots; public final List<String> accessRoots;
        OperationResult(String o,String n,String name,List<String> p,boolean ok,String m,Details d) { this(o,n,name,p,ok,m,d,ok?ErrorCode.NONE:ErrorCode.PROVIDER_FAILURE,Collections.<String>emptyList()); }
        OperationResult(String o,String n,String name,List<String> p,boolean ok,String m,Details d,ErrorCode code,List<String> reauth) { oldUri=o;newUri=n;newName=name;affectedParents=Collections.unmodifiableList(new ArrayList<>(p));success=ok;message=m;details=d;errorCode=code==null?ErrorCode.PROVIDER_FAILURE:code;reauthRoots=Collections.unmodifiableList(new ArrayList<>(reauth==null?Collections.<String>emptyList():reauth)); accessRoots=reauthRoots; }
    }

    private List<String> rootsOrPrefs(List<String> roots) { return roots == null ? libraryRoots() : new ArrayList<>(roots); }
    private Uri sourceUri(LibraryRules.VideoEntry v) { return v == null || v.uri == null ? null : Uri.parse(v.uri); }
    private Uri parentUri(LibraryRules.VideoEntry v, Uri source) { Uri p = v == null || v.parentKey == null ? null : Uri.parse(v.parentKey); return asDocumentUri(p != null ? p : source); }
    private String guardSource(LibraryRules.VideoEntry v, Uri source, List<String> roots) { if (v == null || source == null) return "Missing source video"; if (!isInRoots(source, roots) || !isInRoots(parentUri(v, source), roots)) return hasSelectedBinding(source,roots)?"Folder access unavailable; selected source scope could not be verified":"Source is outside selected folders"; return null; }
    private List<String> parents(LibraryRules.VideoEntry v, Uri actual) { List<String> r = new ArrayList<>(); if (v != null && v.parentKey != null) r.add(v.parentKey); if (actual != null) { Uri p=parentUri(v,actual); if (p != null && !r.contains(p.toString())) r.add(p.toString()); } return r; }
    /** Converts only content URIs, preserving an existing document URI before handling a pure tree. */
    private Uri asDocumentUri(Uri uri) {
        if (uri == null || uri.getAuthority() == null || !"content".equals(uri.getScheme())) return null;
        try { DocumentsContract.getDocumentId(uri); return uri; }
        catch (Exception ignored) { }
        try {
            if (DocumentsContract.isTreeUri(uri))
                return DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri));
        } catch (Exception ignored) { }
        return null;
    }
    private boolean sameProvider(Uri a, Uri b) { return a != null && b != null && a.getAuthority() != null && a.getAuthority().equals(b.getAuthority()); }
    /** Document identity intentionally ignores tree aliases: provider authority + document id. */
    private boolean sameDocumentIdentity(Uri a, Uri b) {
        try { return sameProvider(a, b) && DocumentsContract.getDocumentId(asDocumentUri(a)).equals(DocumentsContract.getDocumentId(asDocumentUri(b))); }
        catch (Exception ignored) { return false; }
    }
    private String writeGuard(Uri source, List<String> roots) {
        if (source == null || roots == null) return "Folder access unavailable; reselect the library folder";
        try {
            List<android.content.UriPermission> grants=context.getContentResolver().getPersistedUriPermissions();
            boolean readable=false;
            for (String value : roots) if (isInRoots(source, Collections.singletonList(value))) {
                LibraryAccessManager.Grant g=accessManager.grantFor(Uri.parse(value), grants);
                if(g!=null && g.mode==LibraryAccessManager.Mode.READ_WRITE) return null;if(g!=null&&g.mode==LibraryAccessManager.Mode.READ_ONLY)readable=true;
            }
            if(!readable)return "Folder access unavailable; enable access to the existing library root";
        } catch (Exception ignored) { return "Folder access unavailable; reselect the library folder"; }
        return "Folder is read-only; reselect the selected library root with write access in Settings";
    }
    private String destinationWriteGuard(Uri destination, List<String> roots) {
        if (destination == null || roots == null) return "Destination folder access unavailable";
        Uri dest = asDocumentUri(destination);
        if (dest == null || !isDirectory(dest)) return "Destination must be a document folder";
        try {
            List<android.content.UriPermission> grants=context.getContentResolver().getPersistedUriPermissions();
            boolean readable=false;
            for (String value : roots) if (isInRoots(dest, Collections.singletonList(value))) {
                LibraryAccessManager.Grant g=accessManager.grantFor(Uri.parse(value), grants);
                if(g!=null && g.mode==LibraryAccessManager.Mode.READ_WRITE) return null;if(g!=null&&g.mode==LibraryAccessManager.Mode.READ_ONLY)readable=true;
            }
            if(!readable)return "Destination folder access unavailable; enable access to the existing library root";
        } catch (Exception ignored) { return "Destination folder access unavailable"; }
        return "Destination folder is read-only; reselect the selected library root with write access in Settings";
    }
    private boolean isDirectory(Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            return c != null && c.moveToFirst() && DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(0));
        } catch (Exception ignored) { return false; }
    }
    private boolean isInRoots(Uri child, List<String> roots) { if (child == null || roots == null) return false; Uri c=asDocumentUri(child); if (c == null) return false; for (String s: roots) { try { Uri tree=Uri.parse(s); Uri root=asDocumentUri(tree); if (root == null || !sameProvider(c,root)) continue; if (DocumentsContract.getDocumentId(c).equals(DocumentsContract.getDocumentId(root)) || verifiedDescendant(root,c)) return true; } catch (Exception ignored) { } } return false; }
    /** API 26–28 verify by an authorized tree query; DocumentsProvider enforces the tree boundary. */
    private boolean verifiedDescendant(Uri root,Uri child){
        if(android.os.Build.VERSION.SDK_INT>=29)return modernDescendant(root,child);
        try{
            Uri bounded=DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getDocumentId(child));
            try(Cursor c=context.getContentResolver().query(bounded,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){
                return c!=null&&c.moveToFirst()&&DocumentsContract.getDocumentId(child).equals(c.getString(0));
            }
        }catch(Exception e){return false;}
    }
    @android.annotation.TargetApi(29)
    private boolean modernDescendant(Uri root,Uri child){try{return DocumentsContract.isChildDocument(context.getContentResolver(),root,child);}catch(Exception e){return false;}}
    /** Returns a failure message unless a complete child query proves the target name is safe. */
    private String checkNameCollision(Uri parent, String name, Uri source) {
        if (parent == null || name == null) return "Cannot verify destination name; refresh and retry";
        try (Cursor c = context.getContentResolver().query(
                DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent)),
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (c == null || c.getExtras() != null && (c.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING,false)||c.getExtras().containsKey(DocumentsContract.EXTRA_ERROR)))
                return "Cannot verify destination name; refresh and retry";
            String sourceId = null;
            try { sourceId = DocumentsContract.getDocumentId(asDocumentUri(source)); } catch (Exception ignored) { }
            int examined=0;
            while (c.moveToNext()) {
                if(Thread.currentThread().isInterrupted()||++examined>100000||c.isNull(1))return "Cannot verify destination name; let the library update and try again";
                String id = c.isNull(0) ? null : c.getString(0);
                if (name.equalsIgnoreCase(c.isNull(1) ? null : c.getString(1)) && (sourceId == null || !sourceId.equals(id)))
                    return "A different file already has that name";
            }
            return incomplete(c)?"Provider listing is incomplete; let the library update and try again":null;
        } catch (Exception e) { return "Cannot verify destination name; let the library update and try again"; }
    }
    /** Rebuilds provider results using the selected source root, never a temporary destination tree. */
    private Uri canonicalizeReturned(Uri returned, Uri source, List<String> roots) {
        Uri result = asDocumentUri(returned);
        if (result == null || roots == null) return null;
        String id;
        try { id = DocumentsContract.getDocumentId(result); } catch (Exception e) { return null; }
        for (String value : roots) {
            try {
                Uri tree = Uri.parse(value);
                if (sameProvider(tree,result)&&isInRoots(source,Collections.singletonList(value))){
                    Uri candidate=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                    if(isInRoots(candidate,Collections.singletonList(value)))return candidate;
                }
            } catch (Exception ignored) { }
        }
        return null;
    }
    private static ErrorCode classifyPreflight(String m) { if(m==null)return ErrorCode.PROVIDER_FAILURE; if(m.contains("read-only"))return ErrorCode.READ_ONLY; if(m.contains("outside"))return ErrorCode.OUT_OF_SCOPE; if(m.contains("collision")||m.contains("matching name"))return ErrorCode.COLLISION; if(m.contains("support"))return ErrorCode.UNSUPPORTED; if(m.contains("access unavailable"))return ErrorCode.ACCESS_UNAVAILABLE; return ErrorCode.PROVIDER_FAILURE; }
    private static String value(Cursor c,int col,String fallback) { String s=c.getString(col); return s==null?fallback:s; }
    private static long parseLong(String s) { try{return s==null?-1:Long.parseLong(s);}catch(Exception e){return -1;} }
    private static int parseInt(String s) { try{return s==null?-1:Integer.parseInt(s);}catch(Exception e){return -1;} }
    private static String message(Exception e) { return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage(); }
    private OperationResult failure(Uri source,String m) { return failure(source,m, classify(m), rootsFor(source, libraryRoots())); }
    /** URI binding is only a recovery hint, NEVER authorization to mutate. */
    private boolean hasSelectedBinding(Uri uri,List<String> roots){return !boundRoots(uri,roots).isEmpty();}
    private List<String> boundRoots(Uri uri,List<String> roots){List<String> result=new ArrayList<>();if(uri==null||roots==null)return result;for(String root:roots){try{Uri r=Uri.parse(root);if(sameProvider(uri,r)&&DocumentsContract.getTreeDocumentId(uri).equals(DocumentsContract.getDocumentId(asDocumentUri(r))))result.add(root);}catch(Exception ignored){}}return result;}
    private List<String> rootsFor(Uri uri,List<String> roots){List<String> found=boundRoots(uri,roots);for(String root:roots)if(!found.contains(root)&&isInRoots(uri,Collections.singletonList(root)))found.add(root);return found;}
    private OperationResult failure(Uri source,String m,ErrorCode code,List<String> roots) { return new OperationResult(source==null?null:source.toString(), source==null?null:source.toString(), null, Collections.<String>emptyList(), false, m, null, code, roots); }
    private OperationResult ambiguousMutation(Uri source,String message,List<String> affected,List<String> roots){return new OperationResult(source==null?null:source.toString(),source==null?null:source.toString(),null,affected,false,message,null,ErrorCode.AMBIGUOUS,roots);}
    private ErrorCode classify(String m) { if(m==null)return ErrorCode.PROVIDER_FAILURE; if(m.contains("read-only"))return ErrorCode.READ_ONLY; if(m.contains("outside"))return ErrorCode.OUT_OF_SCOPE; if(m.contains("support")||m.contains("unsupported"))return ErrorCode.UNSUPPORTED; if(m.contains("collision")||m.contains("name already")||m.contains("already has that name"))return ErrorCode.COLLISION; if(m.contains("ambiguous")||m.contains("unconfirmed"))return ErrorCode.AMBIGUOUS; if(m.contains("access unavailable"))return ErrorCode.ACCESS_UNAVAILABLE; return ErrorCode.PROVIDER_FAILURE; }
    private interface Work { OperationResult run(); }
    private static OperationResult safely(Work w) { try{return w.run();}catch(Exception e){return new OperationResult(null,null,null,Collections.<String>emptyList(),false,"Operation failed: "+message(e),null);} }
    @Override public void close() { worker.shutdownNow(); accessManager.close(); }
}
