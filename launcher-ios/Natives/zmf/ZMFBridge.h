// Minecraft: Marvel AI - ZMF Technologies
// File-based bridge between the iOS launcher and the ZMF LivingPlayer AI Fabric mod.
// The mod writes <gameDir>/zmf-ai/status.json about once per second while a world is open
// and reads <gameDir>/zmf-ai/commands.jsonl (fixed command vocabulary only).
#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

@interface ZMFBridge : NSObject

/// Game directory of the currently selected launcher profile (same rule as JavaLauncher.m).
+ (NSString *)currentGameDirectory;
/// <gameDir>/zmf-ai
+ (NSString *)aiDirectory;
/// Latest status written by the mod, or nil if the game has not run yet.
+ (nullable NSDictionary *)readStatus;
/// Seconds since the mod last wrote status.json (large if never).
+ (NSTimeInterval)statusAge;
/// Persisted AI configuration (zmf-ai/config.json), created with defaults if missing.
+ (NSMutableDictionary *)readConfig;
+ (BOOL)writeConfig:(NSDictionary *)config;
/// Appends one command for the mod: cmd = prompt|mode|hero|perf|stop|resume|device|weights
+ (BOOL)sendCommand:(NSDictionary *)command;
/// Hero presets: bundled (app bundle zmf/presets) and user (zmf-ai/presets).
+ (NSArray<NSDictionary *> *)heroPresets;
/// Copies a user-chosen preset JSON into zmf-ai/presets after validating its basic shape.
+ (nullable NSString *)importPresetFromURL:(NSURL *)url error:(NSError **)error;
/// Per-world AI memory files (zmf-ai/memory/*.json) with parsed summaries.
+ (NSArray<NSDictionary *> *)memoryFiles;
/// Jar files in the current profile's mods folder.
+ (NSArray<NSString *> *)installedMods;
/// Installs/updates the bundled ZMF LivingPlayer AI jar into <gameDir>/mods when the profile is a
/// Fabric profile. Returns a human readable result, or nil if nothing was needed.
+ (nullable NSString *)installBundledModIntoGameDir:(NSString *)gameDir versionId:(nullable NSString *)versionId;
/// Minecraft version the bundled runtime targets.
+ (NSString *)targetMinecraftVersion;
/// One-tap setup: creates the "Marvel AI" profile (Fabric loader for the target version),
/// downloads Fabric API from Modrinth and installs the bundled runtime. Calls back on the main
/// queue with a human-readable summary; ok is NO if any step failed (the summary says which).
+ (void)setupMarvelAIWithCompletion:(void (^)(BOOL ok, NSString *summary))completion;
/// YES once setupMarvelAI has completed successfully on this device.
+ (BOOL)isMarvelAISetUp;
/// Path of the AI jar shipped inside the app bundle (nil if the build did not include it).
+ (nullable NSString *)bundledModPath;

@end

NS_ASSUME_NONNULL_END
