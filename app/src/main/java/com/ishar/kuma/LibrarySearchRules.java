package com.ishar.kuma;

import java.util.ArrayList;
import java.util.List;

/** Inline search derives only from the selected-root scan snapshot. */
public final class LibrarySearchRules {
    private LibrarySearchRules() {}
    public static boolean matches(String value,String query) {
        return LibraryViewRules.matchesName(value,query);
    }
    public static boolean folderMatches(LibraryRules.FolderEntry folder,String query) {
        if(folder==null)return false;
        if(matches(folder.displayName,query))return true;
        for(LibraryRules.VideoEntry v:folder.videos)if(videoMatches(v,query))return true;
        return false;
    }
    public static boolean videoMatches(LibraryRules.VideoEntry video,String query) {
        return video!=null&&matches(video.name,query);
    }
    public static List<LibraryRules.FolderEntry> folders(List<LibraryRules.FolderEntry> input,String query,
            LibraryViewRules.Criterion criterion,boolean descending) {
        return LibraryViewRules.filterFolders(input,query,false,criterion,descending);
    }
    public static List<LibraryRules.VideoEntry> videos(List<LibraryRules.FolderEntry> input,String query,
            LibraryViewRules.Criterion criterion,boolean descending) {
        List<LibraryRules.VideoEntry> all=new ArrayList<>();
        if(input!=null)for(LibraryRules.FolderEntry f:input)if(f!=null)all.addAll(f.videos);
        return LibraryViewRules.filterAndSort(all,query,false,criterion,descending);
    }
}
