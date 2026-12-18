#!/usr/bin/env python3
"""Static source checks; not Android/device acceptance."""
from pathlib import Path
import argparse,json,re,zipfile
p=argparse.ArgumentParser();p.add_argument('--baseline',type=Path,required=True);args=p.parse_args()
r=Path(__file__).resolve().parents[1];base='app/src/main/java/im/rey/kuma/privateplayer/'
def src(name):return (r/base/name).read_text()
main=src('MainActivity.java');player=src('PlayerActivity.java');move=src('MoveDestinationChooser.java');policy=src('SubtitleAvailabilityPolicy.java');memory=src('SubtitleMemory.java');rules=src('LibraryRules.java')
checks={}
def check(name,ok):
 checks[name]='PASS' if ok else 'FAIL'
 if not ok:raise AssertionError(name)
build=(r/'app/build.gradle').read_text()
check('version_1_0_2_code_10002','versionCode 10002' in build and bool(re.search(r'versionName\s+[\'"]1\.0\.2[\'"]',build)))
check('same_application_id',"applicationId 'im.rey.kuma.privateplayer'" in build)
check('arm64_only','abiFilters \'arm64-v8a\'' in build and 'x86' not in build)
check('media3_not_vlc','androidx.media3:media3-exoplayer:1.5.1' in build and 'videolan' not in build.lower() and 'libvlc' not in main.lower()+player.lower())
manifest=(r/'app/src/main/AndroidManifest.xml').read_text();check('no_internet_permission','android.permission.INTERNET' not in manifest)
check('subtitle_badge_shown_in_both_video_lists',main.count('videoNameRow(v,15)')==2 and 'label("SUB",9,teal)' in main)
check('badge_accessible_and_explicit','Local subtitle available' in main and 'setContentDescription' in main)
check('cached_sidecar_index_used','SubtitleAvailabilityPolicy.index(repo.sidecarSnapshot())' in main and 'SubtitleAvailabilityPolicy.available(video,subtitleIndex' in main)
check('badge_rechecked_after_playback_return','@Override protected void onResume(){super.onResume();if(repo!=null&&!destroyed&&screen!=MORE)renderActiveLibrary();}' in main)
check('remembered_subtitle_only_if_private_file_exists','subtitleMemory.file(video.uri)!=null' in main and 'return result.isFile() ? result : null;' in memory)
check('sidecar_matching_is_same_parent_and_video_stem','safe(sidecar.parentKey)' in policy and 'videoStem + "."' in policy and 'safe(s.parentKey)' in rules and 'isLanguageVariant' in rules)
check('no_content_uri_probe_for_badge','openFileDescriptor' not in policy and 'ContentResolver' not in policy and 'query(' not in policy)
check('badge_refreshes_from_indexed_snapshots','subtitleIndex=SubtitleAvailabilityPolicy.index(repo.sidecarSnapshot())' in main and 'repo.scan(new VideoRepository.Callback()' in main)
check('move_and_rename_transfer_subtitle_and_delete_clears','memory.transfer(video.uri,result.newUri)' in main and 'memory.forget(video.uri)' in main)
check('readable_move_summary','videos.size()==1?"1 video":videos.size()+" videos"' in move and 'Move "+(videos.size()==1?"1 video":videos.size()+" videos")+" to' in move)
check('move_confirmation_retained','"Confirm move"' in move and 'listener.onDestination(Uri.parse(target.uri))' in move)
check('move_browser_has_pinned_move_cancel','"Move here"' in move and '"Cancel"' in move)
check('validation_copy_compact','"Checking…"' in move and 'return "Ready"' in move and '"Check both folders before retrying"' in move)
check('access_explanation_only_when_required','"Write access needed"' in move and '"Enable file changes"' in move and 'ErrorCode.READ_ONLY' in move)
check('permission_upgrade_keeps_roots_and_explicit_retry','requestWriteAccess(r)' in main and 'Existing roots, cached contents and useful read grants were not removed.' in main and 'No file action was retried.' in main)
check('all_root_access_actions_remain','"Enable file changes"' in main and '"Remove"' in main and 'result.message()' in main)
check('settings_no_about_paragraph','"ABOUT KUMA"' not in main and 'Some providers cannot report changes immediately' not in main)
check('settings_compact_grouping','settingsSection("FOLDERS")' in main and 'settingsSection("NOTICES")' in main and 'new LinearLayout.LayoutParams(-1,dp(32))' in main)
check('settings_add_root_and_notices_preserved','"Add library folder"' in main and '"Third-party notices"' in main and '"Apache 2.0 license"' in main)
check('player_branding_removed','LOCAL • PRIVATE' not in player and 'Original ratio • local playback' not in player)
check('static_player_status_hidden','status.setVisibility(View.GONE)' in player and 'setPlayerStatus("")' in player)
check('transient_seek_buffer_error_feedback','Seeking… ' in player and 'setPlayerStatus("Buffering…")' in player and 'setPlayerStatus("Playback unavailable")' in player)
check('tv_phone_control_hint_retained','Playing on your TV\\nUse the phone controls' in player)
keys=['subtitles','previous','rewind300','rewind10','play','forward10','forward300','next','fit'];pos=[player.index('control("'+k+'"') for k in keys]
check('all_nine_player_controls_preserved',pos==sorted(pos))
check('exact_seek_and_feedback_preserved','player.setSeekParameters(SeekParameters.EXACT)' in player and 'seekTo(request.positionMs)' in player and 'Seeking… ' in player)
check('manual_visibility_and_orientation_preserved','controlsHidden' in player and 'SCREEN_ORIENTATION_SENSOR_LANDSCAPE' in player)
check('sidecar_and_embedded_player_behavior_untouched','restoreRememberedSubtitle();' in player and 'setSubtitleConfigurations(subtitles)' in player)
with zipfile.ZipFile(args.baseline) as z:
 for name in ['VideoRepository.java','LibraryIndex.java','LibraryRules.java','LibraryViewRules.java','LibrarySearchRules.java','LibraryReconcilePolicy.java','ExactSeekCoordinator.java','LibraryAccessManager.java','ExternalDisplayController.java','SubtitleRoundTripContract.java','LibrarySubtitleRoundTrip.java','VideoFileOperations.java','KumaSheets.java','ControlIcon.java']:
  check('retained_'+name,(r/base/name).read_bytes()==z.read('Kuma-Media3/'+base+name))
 check('manifest_unchanged',(r/'app/src/main/AndroidManifest.xml').read_bytes()==z.read('Kuma-Media3/app/src/main/AndroidManifest.xml'))
print(json.dumps({'kind':'static invariants only; physical Android/SAF/subtitle/player/TV acceptance NOT TESTED','checks':checks},indent=2))
