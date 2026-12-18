package com.ishar.kuma;

import android.content.*;
import android.database.Cursor;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Private cache first; provider queries never run on the UI thread. */
public final class VideoRepository {
    public interface Callback {
        void onLoaded(List<LibraryRules.FolderEntry> folders,List<String> warnings);
        default void onProgress(List<LibraryRules.FolderEntry> folders,List<String> warnings){}
    }
    private static final String PREFS="library_roots",KEY="uris";
    private static final int MAX_NODES=100000,MAX_DEPTH=64,BATCH=4,MAX_OBSERVERS=512;
    private static final long POLL_MS=30000L,QUERY_TIMEOUT_MS=15000L;
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LibraryIndex index;
    private final ScheduledExecutorService executor=Executors.newScheduledThreadPool(2);
    private final Object lock=new Object();
    private final Set<String> queued=new HashSet<>(),dirty=new HashSet<>();
    private final Set<CancellationSignal> activeSignals=new HashSet<>();
    private final Map<String,ContentObserver> observers=new HashMap<>();
    private final List<String> warnings=new ArrayList<>();
    private final AtomicLong epoch=new AtomicLong();
    private volatile boolean closed,foreground=true,initialIndexing,cacheReady;
    private Callback callback;
    private long callbackGeneration;
    private String lastFingerprint="";
    private volatile List<LibraryRules.SidecarEntry> lastSidecars=Collections.emptyList();
    private boolean progressPending;
    private final Runnable delayedProgress = () -> {
        synchronized (lock) { progressPending = false; }
        publishNow(false);
    };

    public VideoRepository(Context c){
        context=c.getApplicationContext();index=new LibraryIndex(context);
        executor.scheduleWithFixedDelay(()->safely(this::enqueueDue),POLL_MS,POLL_MS,TimeUnit.MILLISECONDS);
    }
    public List<String> roots(){
        Set<String> set=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getStringSet(KEY,Collections.emptySet());
        List<String> out=new ArrayList<>(set);Collections.sort(out);return out;
    }
    public void addRoot(Uri tree){
        if(tree==null||closed)return;String root=tree.toString();Set<String> chosen=new HashSet<>(roots());
        if(!chosen.add(root))return;
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putStringSet(KEY,chosen).apply();epoch.incrementAndGet();
        submit(()->{index.addRoot(root,rootDocument(tree),rootName(tree));if(cacheReady)enqueue(rootDocument(tree));});
    }
    public void removeRoot(String root){
        Set<String> chosen=new HashSet<>(roots());if(!chosen.remove(root)||closed)return;
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putStringSet(KEY,chosen).apply();epoch.incrementAndGet();
        unregisterRootObservers(root);
        submit(()->{index.removeRoot(root);try{
            Map<String,Integer> persisted=new LinkedHashMap<>();
            for(UriPermission p:context.getContentResolver().getPersistedUriPermissions())if(p.getUri()!=null){
                int flags=(p.isReadPermission()?Intent.FLAG_GRANT_READ_URI_PERMISSION:0)|(p.isWritePermission()?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0);
                if(flags!=0)persisted.merge(p.getUri().toString(),flags,(a,b)->a|b);
            }
            for(Map.Entry<String,Integer> release:PersistedGrantCleanupPolicy.releasePlan(root,persisted,Intent.FLAG_GRANT_READ_URI_PERMISSION,Intent.FLAG_GRANT_WRITE_URI_PERMISSION).entrySet())
                context.getContentResolver().releasePersistableUriPermission(Uri.parse(release.getKey()),release.getValue());
        }catch(Exception ignored){}syncObserversToIndex();publish(true);});
    }
    /** The cache is read/published before provider work is scheduled. */
    public void scan(Callback cb){
        if(cb==null||closed)return;synchronized(lock){callback=cb;callbackGeneration++;}
        submit(()->{
            List<String> chosen=roots();
            for(String stale:index.rootList())if(!chosen.contains(stale))index.removeRoot(stale);
            for(String root:chosen){Uri tree=Uri.parse(root);index.addRoot(root,rootDocument(tree),rootName(tree));}
            initialIndexing=hasUncheckedDiscovery();publish(!initialIndexing);cacheReady=true;
            registerObservers();enqueueInitialWork();enqueueDue();
        });
    }
    public void startWatching(Callback cb){scan(cb);}
    public void stopWatching(){setForeground(false);}
    public void setForeground(boolean value){
        foreground=value;
        if(!value){synchronized(lock){for(CancellationSignal signal:activeSignals)signal.cancel();}return;}
        submit(()->{if(!cacheReady)return;List<String> pending;synchronized(lock){pending=new ArrayList<>(dirty);dirty.clear();}for(String uri:pending)enqueue(uri);enqueueDue();});
    }
    public boolean isInitialIndexing(){return initialIndexing;}
    public void requestReconcile(){submit(this::enqueueDue);}
    public void notifyMutation(){requestReconcile();}
    public void invalidateParents(Collection<String> parents){
        if(parents==null)return;List<String> copy=new ArrayList<>(parents);
        submit(()->{for(String parent:copy){String canonical=canonicalDirectory(parent);if(canonical!=null)enqueue(canonical);}});
    }
    public List<LibraryRules.SidecarEntry> sidecarsFor(LibraryRules.VideoEntry v){return LibraryRules.matchingSidecars(v,lastSidecars);}
    /** Stores a duration learned during thumbnail decoding; republishes so the row can show it. */
    public void updateDuration(String uri,long durationMs){
        if(uri==null||durationMs<=0||closed)return;
        submit(()->{index.updateDuration(uri,durationMs);publish(true);});
    }
    public interface DirectorySnapshotCallback { void onLoaded(List<DirectorySnapshot> directories); }
    /** Immutable cache-only directory snapshot; callback is always posted to the main looper. */
    public static final class DirectorySnapshot {
        public final String uri, name, parent, root, provider;
        public final boolean complete;
        public final List<String> entryNames;
        DirectorySnapshot(String u, String n, String p, String r, boolean done, Collection<String> names) {
            uri=u; name=n==null?"Folder":n; parent=p; root=r; complete=done;entryNames=Collections.unmodifiableList(new ArrayList<>(names));
            Uri parsed=Uri.parse(u); provider=parsed.getAuthority()==null?"":parsed.getAuthority();
        }
    }
    /** Reads only the persistent index on the repository worker; no provider query is performed. */
    public void directorySnapshot(final DirectorySnapshotCallback cb) {
        if(cb==null||closed)return;
        submit(()->{
            final Set<String> chosen=new HashSet<>(roots());
            final List<DirectorySnapshot> out=new ArrayList<>();
            List<LibraryIndex.Directory> dirs=index.allDirs();Map<String,List<String>> names=new HashMap<>();
            for(LibraryIndex.Directory d:dirs)if(d.parent!=null)names.computeIfAbsent(d.parent,k->new ArrayList<>()).add(d.name);
            for(boolean sidecar:new boolean[]{false,true})for(LibraryIndex.Media media:index.media(sidecar))names.computeIfAbsent(media.parent,k->new ArrayList<>()).add(media.name);
            for(LibraryIndex.Directory d:dirs) if(chosen.contains(d.root))
                out.add(new DirectorySnapshot(d.uri,d.name,d.parent,d.root,d.complete,names.getOrDefault(d.uri,Collections.emptyList())));
            main.post(()->{if(!closed)cb.onLoaded(Collections.unmodifiableList(out));});
        });
    }
    public List<LibraryRules.SidecarEntry> sidecarSnapshot(){return lastSidecars;}
    private void enqueueInitialWork(){
        if(!foreground||closed)return;
        for(LibraryIndex.Directory d:index.allDirs())if(d.attempted==0)enqueue(d.uri);
    }
    private boolean hasUncheckedDiscovery(){for(LibraryIndex.Directory d:index.allDirs())if(d.attempted==0)return true;return false;}
    private void enqueueDue(){
        if(!cacheReady||!foreground||closed)return;
        // Adaptive batch: small libraries keep the cheap default; large ones finish a full
        // cycle in minutes instead of an hour (500 folders at batch 4 / 30 s took ~62 min).
        int total=index.allDirs().size();
        int batch=Math.max(BATCH,Math.min(32,total/10));
        for(LibraryIndex.Directory d:index.due(System.currentTimeMillis()-POLL_MS,batch))enqueue(d.uri);
    }
    private String canonicalDirectory(String value){
        String key=identity(value);if(key.isEmpty())return null;
        for(LibraryIndex.Directory d:index.allDirs())if(identity(d.uri).equals(key)&&roots().contains(d.root))return d.uri;
        return null;
    }
    private void enqueue(String uri){
        if(uri==null||closed)return;
        synchronized(lock){if(!foreground){dirty.add(uri);return;}if(!queued.add(uri)){dirty.add(uri);return;}}
        submit(()->{
            try{reconcile(uri);}finally{
                boolean noWork,repeat;
                synchronized(lock){queued.remove(uri);repeat=foreground&&dirty.remove(uri);if(!foreground)dirty.add(uri);noWork=queued.isEmpty();}
                if(repeat)enqueue(uri);
                if(!closed&&initialIndexing&&noWork&&!hasUncheckedDiscovery()){initialIndexing=false;publish(true);}
            }
        });
    }
    private void reconcile(String uri){
        if(closed||!foreground)return;
        LibraryIndex.Directory target=null;List<LibraryIndex.Directory> before=index.allDirs();
        for(LibraryIndex.Directory d:before)if(d.uri.equals(uri)&&roots().contains(d.root)){target=d;break;}
        if(target==null)return;
        Set<String> known=new HashSet<>(),ancestors=new HashSet<>();Map<String,String> parents=new HashMap<>();
        for(LibraryIndex.Directory d:before)if(d.root.equals(target.root)){known.add(d.uri);parents.put(d.uri,d.parent);}
        String cursor=target.uri;int depth=-1;
        while(cursor!=null&&ancestors.add(cursor)){depth++;cursor=parents.get(cursor);}
        long myEpoch=epoch.get(),now=System.currentTimeMillis();index.markAttempt(target.root,target.uri,now);
        List<LibraryIndex.Media> videos=new ArrayList<>(),sidecars=new ArrayList<>();List<LibraryIndex.Directory> children=new ArrayList<>();
        boolean complete=true,loading=false,limit=false,cancelled=false,cursorNull=false;
        CancellationSignal signal=new CancellationSignal();synchronized(lock){activeSignals.add(signal);}
        Runnable timeout=signal::cancel;main.postDelayed(timeout,QUERY_TIMEOUT_MS);
        try{
            Uri tree=Uri.parse(target.root),document=Uri.parse(target.uri);
            Uri childUri=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getDocumentId(document));
            String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED};
            try(Cursor c=context.getContentResolver().query(childUri,columns,null,null,null,signal)){
                if(c==null){cursorNull=true;complete=false;addWarning("A folder returned no listing; its cached contents were retained.");}
                else{
                    Uri notification=c.getNotificationUri();if(notification!=null)observe(notification,target.root,target.uri);
                    Bundle extras=c.getExtras();loading=extras!=null&&(extras.getBoolean(DocumentsContract.EXTRA_LOADING,false)||extras.containsKey(DocumentsContract.EXTRA_ERROR));
                    int count=0;
                    while(!loading&&c.moveToNext()){
                        if(signal.isCanceled()||closed||!foreground){cancelled=true;complete=false;break;}
                        if(++count>MAX_NODES){limit=true;complete=false;addWarning("Folder entry limit reached; cached contents were retained.");break;}
                        String id=c.getString(0),name=c.getString(1),mime=c.getString(2);
                        if(id==null||name==null){complete=false;continue;}
                        String child=DocumentsContract.buildDocumentUriUsingTree(tree,id).toString();
                        if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){
                            if(depth>=MAX_DEPTH||ancestors.contains(child)){limit=true;complete=false;addWarning("A folder depth/cycle limit was reached; cached contents were retained.");continue;}
                            children.add(new LibraryIndex.Directory(child,name,target.uri,target.root,0,0,false));
                        }else if(LibraryRules.isVideoName(name))videos.add(new LibraryIndex.Media(child,name,target.uri,target.name,c.isNull(3)?0:Math.max(0,c.getLong(3)),c.isNull(4)?0:Math.max(0,c.getLong(4))));
                        else if(LibraryRules.isSidecarName(name))sidecars.add(new LibraryIndex.Media(child,name,target.uri,"",0,0));
                    }
                    extras=c.getExtras();if(extras!=null&&(extras.getBoolean(DocumentsContract.EXTRA_LOADING,false)||extras.containsKey(DocumentsContract.EXTRA_ERROR)))loading=true;
                    if(loading){complete=false;addWarning("A provider is still loading or reported an error; cached contents were retained.");}
                }
            }
        }catch(Exception e){complete=false;cancelled=signal.isCanceled();addWarning("Folder access unavailable; cached contents were retained. "+message(e));}
        finally{main.removeCallbacks(timeout);synchronized(lock){activeSignals.remove(signal);}}
        if(closed||epoch.get()!=myEpoch||!roots().contains(target.root))return;
        cancelled=cancelled||signal.isCanceled()||!foreground;
        boolean prune=LibraryReconcilePolicy.mayPrune(complete,cancelled,loading,limit,cursorNull);
        // A fully successful listing proves earlier transient warnings are stale; drop them
        // instead of showing them for the rest of the process. Still-failing folders re-add
        // their warning on their next reconcile (at most one poll cycle later).
        if(prune)synchronized(warnings){warnings.clear();}
        index.reconcile(target.root,target.uri,now,prune?now:target.checked,videos,sidecars,children,prune);
        for(LibraryIndex.Directory child:children)if(LibraryReconcilePolicy.shouldEnqueueChild(known.contains(child.uri),true))enqueue(child.uri);
        registerObservers();publish(false);
    }
    private void publish(boolean loaded){
        if (!loaded) {
            synchronized (lock) {
                if (closed || callback == null || progressPending) return;
                progressPending = true;
            }
            main.postDelayed(delayedProgress, 225L);
            return;
        }
        main.removeCallbacks(delayedProgress);
        synchronized (lock) { progressPending = false; }
        publishNow(true);
    }
    private void publishNow(boolean loaded){
        if(closed)return;Callback cb;long generation;synchronized(lock){cb=callback;generation=callbackGeneration;}if(cb==null)return;
        List<String> chosen=roots();Set<String> seen=new HashSet<>();List<LibraryRules.VideoEntry> videos=new ArrayList<>();
        for(LibraryIndex.Media m:index.media(false))if(selectedUri(m.uri,chosen)&&seen.add(identity(m.uri)))videos.add(new LibraryRules.VideoEntry(m.uri,m.name,m.parent,m.parentName,m.size,m.modified,m.duration));
        seen.clear();List<LibraryRules.SidecarEntry> sidecars=new ArrayList<>();
        for(LibraryIndex.Media m:index.media(true))if(selectedUri(m.uri,chosen)&&seen.add(identity(m.uri)))sidecars.add(new LibraryRules.SidecarEntry(m.uri,m.name,m.parent));
        List<String> notices;synchronized(warnings){notices=new ArrayList<>(warnings);}
        String fingerprint=LibraryReconcilePolicy.fingerprint(videos,sidecars,notices);
        synchronized(lock){if(!loaded&&fingerprint.equals(lastFingerprint))return;lastFingerprint=fingerprint;}
        lastSidecars=Collections.unmodifiableList(sidecars);List<LibraryRules.FolderEntry> folders=LibraryRules.groupDirectFolders(videos);
        main.post(()->{synchronized(lock){if(closed||generation!=callbackGeneration)return;}if(loaded)cb.onLoaded(folders,notices);else cb.onProgress(folders,notices);});
    }
    private boolean selectedUri(String value,List<String> chosen){
        try{Uri uri=Uri.parse(value);String id=DocumentsContract.getTreeDocumentId(uri);for(String root:chosen){Uri candidate=Uri.parse(root);if(Objects.equals(uri.getAuthority(),candidate.getAuthority())&&id.equals(DocumentsContract.getTreeDocumentId(candidate)))return true;}return false;}catch(Exception e){return false;}
    }
    private void registerObservers(){
        if(closed||!cacheReady)return;
        List<LibraryIndex.Directory> dirs=index.allDirs();
        syncObserversToIndex(dirs);
        Set<String> chosen=new HashSet<>(roots());
        for(LibraryIndex.Directory d:dirs)if(chosen.contains(d.root)){
            synchronized(lock){if(observers.size()>=MAX_OBSERVERS){addWarning("Folder watch limit reached; changes in some folders are detected by periodic checks instead.");return;}}
            Uri tree=Uri.parse(d.root);observe(DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getDocumentId(Uri.parse(d.uri))),d.root,d.uri);
        }
    }
    private void syncObserversToIndex(){ syncObserversToIndex(index.allDirs()); }
    private void syncObserversToIndex(List<LibraryIndex.Directory> dirs){
        Set<String> chosen=new HashSet<>(roots()),activeDirectories=new HashSet<>();
        for(LibraryIndex.Directory d:dirs)if(chosen.contains(d.root))activeDirectories.add(ObserverPolicy.directoryKey(d.root,d.uri));
        List<ContentObserver> staleObservers=new ArrayList<>();
        synchronized(lock){
            for(String key:ObserverPolicy.staleObserverKeys(new ArrayList<>(observers.keySet()),activeDirectories)){
                ContentObserver observer=observers.remove(key);if(observer!=null)staleObservers.add(observer);
            }
        }
        for(ContentObserver observer:staleObservers)try{context.getContentResolver().unregisterContentObserver(observer);}catch(Exception ignored){}
    }
    private void observe(Uri notification,String root,String directory){
        String key=root+"\n"+directory+"\n"+notification;
        synchronized(lock){
            if(closed||observers.size()>=MAX_OBSERVERS||observers.containsKey(key))return;
            ContentObserver observer=new ContentObserver(main){@Override public void onChange(boolean self,Uri changed){invalidateParents(Collections.singletonList(directory));}};
            try{context.getContentResolver().registerContentObserver(notification,true,observer);observers.put(key,observer);}catch(Exception ignored){}
        }
    }
    private void unregisterRootObservers(String root){
        List<ContentObserver> remove=new ArrayList<>();synchronized(lock){for(Iterator<Map.Entry<String,ContentObserver>> i=observers.entrySet().iterator();i.hasNext();){Map.Entry<String,ContentObserver> e=i.next();if(e.getKey().startsWith(root+"\n")){remove.add(e.getValue());i.remove();}}}
        for(ContentObserver observer:remove)try{context.getContentResolver().unregisterContentObserver(observer);}catch(Exception ignored){}
    }
    private static String rootDocument(Uri tree){return DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree)).toString();}
    private static String rootName(Uri tree){String id=DocumentsContract.getTreeDocumentId(tree);int p=Math.max(id.lastIndexOf('/'),id.lastIndexOf(':'));return p>=0&&p+1<id.length()?id.substring(p+1):"Selected folder";}
    private static String identity(String value){
        if(value==null)return "";try{Uri uri=Uri.parse(value);String id;try{id=DocumentsContract.getDocumentId(uri);}catch(Exception e){id=DocumentsContract.getTreeDocumentId(uri);}return LibraryReconcilePolicy.identity(uri.getAuthority(),id);}catch(Exception e){return "";}
    }
    private void addWarning(String text){synchronized(warnings){if(warnings.size()<16&&!warnings.contains(text))warnings.add(text);}}
    private static String message(Exception e){return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
    private void submit(Runnable work){if(!closed)try{executor.execute(()->safely(work));}catch(RejectedExecutionException ignored){}}
    private void safely(Runnable work){if(closed)return;try{work.run();}catch(Exception e){if(!closed){addWarning("Library update deferred; cached entries were retained. "+message(e));if(cacheReady)publish(true);}}}
    public void close(){
        List<ContentObserver> remove;synchronized(lock){if(closed)return;closed=true;epoch.incrementAndGet();callback=null;for(CancellationSignal signal:activeSignals)signal.cancel();remove=new ArrayList<>(observers.values());observers.clear();}
        for(ContentObserver observer:remove)try{context.getContentResolver().unregisterContentObserver(observer);}catch(Exception ignored){}
        main.removeCallbacksAndMessages(null);executor.shutdownNow();
        Thread cleanup=new Thread(()->{try{executor.awaitTermination(30,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}if(executor.isTerminated())index.close();},"Kuma-index-close");cleanup.setDaemon(true);cleanup.start();
    }
}
