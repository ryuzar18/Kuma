#!/usr/bin/env python3
"""Static v13 invariants only; does not claim Android-device acceptance."""
from pathlib import Path
import json
import re

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/im/rey/kuma/privateplayer'
tests = root / 'app/src/test/java/im/rey/kuma/privateplayer'
android_tests = root / 'app/src/androidTest/java/im/rey/kuma/privateplayer'
def source(name):
    return (base / name).read_text()
def test(name):
    return (tests / name).read_text()

main = source('MainActivity.java')
player = source('PlayerActivity.java')
move_chooser = source('MoveDestinationChooser.java')
repo = source('VideoRepository.java')
thumb = source('ThumbnailLoader.java')
thumb_test = test('ThumbnailLoaderTest.java')
access = source('LibraryAccessManager.java')
access_test = test('LibraryAccessManagerPolicyTest.java')
rules = source('LibraryRules.java')
rules_test = test('LibraryRulesTest.java')
ops = source('VideoFileOperations.java')
ops_test = test('VideoFileOperationsPolicyTest.java')
index = source('LibraryIndex.java')
index_test = (android_tests / 'LibraryIndexMigrationTest.java').read_text()
layout_test = test('PlayerLayoutPolicyTest.java')
sheets = source('KumaSheets.java')
seek = source('ExactSeekCoordinator.java')
policy = source('SubtitleAvailabilityPolicy.java')
build = (root / 'app/build.gradle').read_text()
manifest = (root / 'app/src/main/AndroidManifest.xml').read_text()
all_main = '\n'.join(p.read_text(errors='ignore').lower() for p in (root / 'app/src/main').rglob('*') if p.is_file())
checks = {}
def check(name, condition):
    checks[name] = 'PASS' if condition else 'FAIL'
    if not condition:
        raise AssertionError(name)

check('version_1_0_4_code_10004', 'versionCode 10004' in build and bool(re.search(r'versionName\s+[\'"]1\.0\.4[\'"]', build)) and 'v1.0.4' in main)
check('application_identity_and_arm64_only', "applicationId 'im.rey.kuma.privateplayer'" in build and "abiFilters 'arm64-v8a'" in build and 'x86' not in build)
check('media3_no_vlc_or_google_cast', 'androidx.media3:media3-exoplayer:1.5.1' in build and 'videolan' not in build.lower() and 'libvlc' not in (main + player).lower() and 'cast' not in build.lower())
check('no_internet_or_online_subtitle_integration', 'android.permission.INTERNET' not in manifest and 'subtitlecat' not in all_main and 'subdl' not in all_main)
check('thumbnail_subscriber_snapshot_and_pending_cleanup', 'Subscribers<ImageView>' in thumb and 'deliverySnapshot' in thumb and 'finally' in thumb and 'pending.remove(request.uri)' in thumb and 'concurrentRebindsCanBeSnapshottedWithoutLosingSubscribers' in thumb_test)
check('saf_rejects_write_only_and_preserves_prior_grants', 'returnedMode(true' in main and 'ReturnedMode.INVALID' in main and 'persistedModeFlags(candidate)' in main and 'catch(Exception verificationError){releaseNewlyPersistedGrant(candidate,persistFlags,previousFlags);throw verificationError;}' in main and 'newlyPersistedFlags(int requestedFlags,int previousFlags)' in source('LibraryAccessManager.java') and 'releasePersistableUriPermission(candidate,newlyPersisted)' in main and 'onlyReadablePickerResultsAreEligibleForPersistence' in access_test and 'cleanupReleasesOnlyModesAddedByThisAttempt' in access_test)
check('sidecar_suffixes_are_defined_and_tested', 'Locale.getISOLanguages()' in rules and 'NUMERIC_REGIONS' in rules and 'SIDECAR_FLAGS' in rules and 'sidecarsAcceptDefinedLanguageRegionAndIntentionalFlagsOnly' in rules_test)
check('file_mutation_results_are_revalidated', 'returnedVideoName(actual)' in ops and 'listedAsDirectChild' in ops and 'Policy.confirmReturnedDocument' in ops and 'isAbsentFromCompleteListing(sourceParent,source)' in ops and 'Policy.confirmMoveOutcome' in ops and 'result.success' in main and 'moveRequiresFreshProofThatSourceLeftItsOldParent' in ops_test)
check('ambiguous_mutations_keep_source_identity_for_reconciliation', 'ambiguousMutation(source' in ops and 'mutationParents(video,source,dest)' in ops and 'ambiguous|=result.errorCode==VideoFileOperations.ErrorCode.AMBIGUOUS' in main)
check('sqlite_upgrade_is_additive_and_migration_fixtures_exist', 'static final int VERSION=3' in index and 'ensureColumn(d,"dirs","complete"' in index and 'CREATE TABLE IF NOT EXISTS sidecars' in index and 'DROP TABLE' not in index and 'versionOneMigrationPreservesSelectedRootsAndCachedRows' in index_test and 'versionTwoMigrationPreservesRootsVideosSidecarsAndDirectoryProgress' in index_test)
check('cached_index_and_incomplete_listing_retention_remain', 'new LibraryIndex(context)' in repo and 'enqueueInitialWork()' in repo and 'LibraryReconcilePolicy.mayPrune' in repo and 'onlyCompleteNonLoadingListingMayPrune' in test('LibraryReconcilePolicyTest.java'))
check('subtitle_hunter_remains_separate_and_explicit', 'Search in Subtitle Hunter' in main and 'subtitleRoundTrip.launch(video)' in main and 'com.subtitlehunter.android' in manifest)
check('player_controls_have_accessible_names', 'button.setContentDescription(description)' in player and 'visibilityButton.setContentDescription(controlsHidden?' in player and 'isTouchExplorationEnabled()' in player)
check('search_exposes_focus_and_ime_actions', 'searchInput.setImeOptions' in main and 'searchInput.requestFocus();showKeyboard()' in main and 'showSoftInput(input' in main and 'Close search' in main and 'Clear search text' in main)
check('sheets_are_focusable_scrollable_and_resize_for_ime', 'row.setFocusable(true)' in sheets and 'IMPORTANT_FOR_ACCESSIBILITY_YES' in sheets and 'new ScrollView(activity)' in sheets and 'SOFT_INPUT_ADJUST_RESIZE' in sheets)
check('layout_static_tests_cover_narrow_cutout_and_mirrored_insets', 'narrowWindowWrapsWithoutOverlappingOrClipping' in layout_test and 'barsAndCutoutUseIndependentEdgeMaxima' in layout_test and 'mirroredCutoutInsetsKeepTheControlClusterCentered' in layout_test and 'compactAndLargerTouchCellsNeverExceedAvailableWidth' in layout_test)
check('thumbnail_and_seek_legacy_invariants_remain', 'MAX_QUEUED_JOBS = 96' in thumb and 'getScaledFrameAtTime' in thumb and 'player.setSeekParameters(SeekParameters.EXACT)' in player and 'seekCoordinator.requestOffset' in player and 'generation++' in seek)
check('local_subtitle_import_remains_validated_and_non_autoplay', 'SubtitleRules.validateAndDecode(name,bytes.toByteArray())' in main and 'StandardCopyOption.ATOMIC_MOVE' in main and 'It will load next time you open the video.' in main)
check('about_settings_and_dialog_structure_remain', 'settingsSection("ABOUT")' in main and 'v1.0.4' in main and 'heightPixels*.86f' in sheets)

print(json.dumps({
    'kind': 'static source invariants; Android/provider/device acceptance is not claimed',
    'androidTest': 'migration fixtures compile only; no emulator or device is available',
    'checks': checks,
}, indent=2))
