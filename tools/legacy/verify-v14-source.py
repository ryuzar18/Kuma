#!/usr/bin/env python3
"""Static v14 source invariants; does not claim Android-device acceptance."""
from pathlib import Path
import json
import re

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/im/rey/kuma/privateplayer'
tests = root / 'app/src/test/java/im/rey/kuma/privateplayer'
def source(name):
    return (base / name).read_text()
def test(name):
    return (tests / name).read_text()

main = source('MainActivity.java')
player = source('PlayerActivity.java')
repo = source('VideoRepository.java')
thumb = source('ThumbnailLoader.java')
sheets = source('KumaSheets.java')
seek = source('ExactSeekCoordinator.java')
pagination = source('LibraryPaginationPolicy.java')
observer = source('ObserverPolicy.java')
grants = source('PersistedGrantCleanupPolicy.java')
decode_policy = source('ThumbnailDecodePolicy.java')
build = (root / 'app/build.gradle').read_text()
manifest = (root / 'app/src/main/AndroidManifest.xml').read_text()
theme = (root / 'app/src/main/res/values/themes.xml').read_text()
all_main = '\n'.join(p.read_text(errors='ignore').lower() for p in (root / 'app/src/main').rglob('*') if p.is_file())
checks = {}
def check(name, condition):
    checks[name] = 'PASS' if condition else 'FAIL'
    if not condition:
        raise AssertionError(name)

check('version_1_0_5_code_10005', 'versionCode 10005' in build and bool(re.search(r'versionName\s+[\'"]1\.0\.5[\'"]', build)) and 'v1.0.5' in main)
check('application_identity_minimum_and_arm64', "applicationId 'im.rey.kuma.privateplayer'" in build and 'minSdk 26' in build and "abiFilters 'arm64-v8a'" in build and 'x86' not in build)
check('media3_only_no_cast_or_vlc', 'androidx.media3:media3-exoplayer:1.5.1' in build and 'videolan' not in build.lower() and 'libvlc' not in (main + player).lower() and 'cast' not in build.lower())
check('no_internet_or_online_subtitles', 'android.permission.INTERNET' not in manifest and 'subtitlecat' not in all_main and 'subdl' not in all_main)
check('no_bottom_navigation_or_manual_refresh', 'BottomNavigationView' not in all_main and 'Refresh library' not in main and 'addPageAction("Refresh"' not in main)
check('folder_first_search_and_settings_flow', 'renderFolders()' in main and 'showFolder(final LibraryRules.FolderEntry f)' in main and 'showMore()' in main and 'LOCAL VIDEOS' in main)
check('no_explanatory_library_notes_but_runtime_warnings_remain', 'LIBRARY NOTICES' not in main and 'Providers without reliable change notifications update through bounded automatic checks' not in repo and 'renderWarnings(){for(String warning:warnings)' in main)
check('initial_render_is_paginated', 'PAGE_SIZE = 80' in pagination and 'SEARCH_PAGE_SIZE = 40' in pagination and 'Show more folders' in main and 'Show more videos' in main and 'SEARCH_LIMIT=400' not in main)
check('pagination_policy_has_unit_tests', 'visibleCountNeverExceedsTheRequestedPageOrTotal' in test('LibraryPaginationPolicyTest.java') and 'nextPageAdvancesOnlyUntilAllResultsAreVisible' in test('LibraryPaginationPolicyTest.java'))
check('stale_observers_are_unregistered_after_pruning', 'syncObserversToIndex();' in repo and 'unregisterContentObserver(observer)' in repo and 'ObserverPolicy.staleObserverKeys' in repo and 'pruningDirectoryRemovesItsObserverButKeepsLiveDirectory' in test('ObserverPolicyTest.java'))
check('observer_policy_recovers_capacity', 'removingStaleObserversMakesRoomForNewDirectories' in test('ObserverPolicyTest.java') and 'MAX_OBSERVERS=512' in repo)
check('root_grant_cleanup_matches_aliases_and_actual_uris', 'PersistedGrantCleanupPolicy.releasePlan' in repo and 'Uri.parse(release.getKey())' in repo and 'SafDocumentIdentity.equivalent(selectedRoot, persistedUri)' in grants and 'releasesEveryPersistedAliasForSelectedRootUsingItsOwnUri' in test('PersistedGrantCleanupPolicyTest.java'))
check('descendant_grants_not_released', 'content://p/tree/root/document/root%2Fchild' in test('PersistedGrantCleanupPolicyTest.java') and 'releases.containsKey("content://p/tree/root/document/root%2Fchild")' in test('PersistedGrantCleanupPolicyTest.java'))
check('legacy_thumbnail_allocations_are_serialized_and_bounded', 'LEGACY_DECODE_GATE.acquire()' in thumb and 'LEGACY_DECODE_GATE.release()' in thumb and 'acceptsLegacyFrame(source.getWidth(),source.getHeight())' in thumb and 'MAX_LEGACY_PIXELS = 1920L * 1080L' in decode_policy)
check('thumbnail_memory_policy_has_boundary_and_concurrency_tests', 'legacyFrameDimensionsMustBePositiveAndWithinBound' in test('ThumbnailDecodePolicyTest.java') and 'legacyDecodeGateSerializesConcurrentFrameAllocations' in test('ThumbnailDecodePolicyTest.java'))
check('thumbnail_scaling_recycles_full_frame', 'finally { if(source!=small&&!source.isRecycled())source.recycle(); }' in thumb)
check('kuma_navy_blue_palette_applies_to_library_sheets_player_and_system', 'KumaPalette.ACCENT' in main and 'KumaPalette' in sheets and 'KumaPalette.ACCENT' in player and '#1F9FDA' in theme and '#071321' in theme)
check('kuma_identity_and_original_icon_are_preserved', '<string name="app_name">Kuma</string>' in (root / 'app/src/main/res/values/strings.xml').read_text() and (root / 'app/src/main/res/drawable-nodpi/ic_launcher_foreground.png').is_file())
check('player_exact_seek_and_controls_remain', 'SeekParameters.EXACT' in player and 'seekCoordinator.requestOffset' in player and 'control("rewind300"' in player and 'control("rewind10"' in player and 'control("forward10"' in player and 'control("forward300"' in player)
check('player_manual_visibility_fit_and_hardware_volume_remain', 'visibilityButton.setOnClickListener' in player and 'AspectRatioFrameLayout.RESIZE_MODE_FIT' in player and 'setVolumeControlStream(AudioManager.STREAM_MUSIC)' in player and 'setSeekParameters(SeekParameters.EXACT)' in player)
check('no_player_rotate_more_or_filename_overlay', 'Rotate' not in player and 'More' not in player and 'video_name' not in player)
check('search_focus_and_keyboard_behavior_remains', 'searchInput.setImeOptions' in main and 'searchInput.requestFocus();showKeyboard()' in main and 'renderActiveLibrary();}}; searchHandler.postDelayed' in main)
check('private_subtitle_hunter_round_trip_remains', 'Search in Subtitle Hunter' in main and 'subtitleRoundTrip.launch(video)' in main and 'com.subtitlehunter.android' in manifest)
check('settings_version_and_dialog_structure_remain', 'settingsSection("ABOUT")' in main and 'v1.0.5' in main and 'heightPixels*.86f' in sheets)

print(json.dumps({
    'kind': 'static source invariants; Android/provider/device acceptance is not claimed',
    'checks': checks,
    'total': len(checks),
}, indent=2))
