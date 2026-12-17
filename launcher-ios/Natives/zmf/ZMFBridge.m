#import "ZMFBridge.h"
#import "LauncherPreferences.h"
#import "PLProfiles.h"
#import "utils.h"

@implementation ZMFBridge

+ (NSString *)currentGameDirectory {
    NSString *profileDir = [PLProfiles resolveKeyForCurrentProfile:@"gameDir"] ?: @".";
    return [NSString stringWithFormat:@"%s/instances/%@/%@", getenv("POJAV_HOME"),
            getPrefObject(@"general.game_directory"), profileDir].stringByStandardizingPath;
}

+ (NSString *)aiDirectory {
    NSString *dir = [self.currentGameDirectory stringByAppendingPathComponent:@"zmf-ai"];
    [NSFileManager.defaultManager createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:nil error:nil];
    return dir;
}

+ (NSDictionary *)readJSON:(NSString *)path {
    NSData *data = [NSData dataWithContentsOfFile:path];
    if (!data) return nil;
    id obj = [NSJSONSerialization JSONObjectWithData:data options:NSJSONReadingMutableContainers error:nil];
    return [obj isKindOfClass:NSDictionary.class] ? obj : nil;
}

+ (BOOL)writeJSON:(id)obj toPath:(NSString *)path {
    NSData *data = [NSJSONSerialization dataWithJSONObject:obj options:NSJSONWritingPrettyPrinted error:nil];
    return data && [data writeToFile:path atomically:YES];
}

+ (NSDictionary *)readStatus {
    return [self readJSON:[self.aiDirectory stringByAppendingPathComponent:@"status.json"]];
}

+ (NSTimeInterval)statusAge {
    NSDictionary *attrs = [NSFileManager.defaultManager attributesOfItemAtPath:[self.aiDirectory stringByAppendingPathComponent:@"status.json"] error:nil];
    NSDate *d = attrs.fileModificationDate;
    return d ? -d.timeIntervalSinceNow : DBL_MAX;
}

+ (NSMutableDictionary *)readConfig {
    NSMutableDictionary *c = [[self readJSON:[self.aiDirectory stringByAppendingPathComponent:@"config.json"]] mutableCopy];
    if (!c) c = [NSMutableDictionary dictionary];
    if (!c[@"mode"]) c[@"mode"] = @"MANUAL";
    if (!c[@"performanceMode"]) c[@"performanceMode"] = @"BALANCED";
    if (!c[@"showHud"]) c[@"showHud"] = @YES;
    if (!c[@"weights"]) c[@"weights"] = @{@"abilitySimilarity": @0.35, @"effectiveness": @0.25, @"obtainability": @0.15,
                                          @"compatibility": @0.10, @"resourceEfficiency": @0.10, @"visualSimilarity": @0.05}.mutableCopy;
    if (!c[@"permittedServers"]) c[@"permittedServers"] = @[].mutableCopy;
    return c;
}

+ (BOOL)writeConfig:(NSDictionary *)config {
    return [self writeJSON:config toPath:[self.aiDirectory stringByAppendingPathComponent:@"config.json"]];
}

+ (BOOL)sendCommand:(NSDictionary *)command {
    NSData *line = [NSJSONSerialization dataWithJSONObject:command options:0 error:nil];
    if (!line) return NO;
    NSString *path = [self.aiDirectory stringByAppendingPathComponent:@"commands.jsonl"];
    if (![NSFileManager.defaultManager fileExistsAtPath:path]) [NSFileManager.defaultManager createFileAtPath:path contents:nil attributes:nil];
    NSFileHandle *fh = [NSFileHandle fileHandleForWritingAtPath:path];
    if (!fh) return NO;
    [fh seekToEndOfFile];
    [fh writeData:line];
    [fh writeData:[@"\n" dataUsingEncoding:NSUTF8StringEncoding]];
    [fh closeFile];
    return YES;
}

+ (NSArray<NSDictionary *> *)presetsInDirectory:(NSString *)dir source:(NSString *)source {
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *f in [NSFileManager.defaultManager contentsOfDirectoryAtPath:dir error:nil]) {
        if (![f.pathExtension isEqualToString:@"json"] || [f isEqualToString:@"index.json"]) continue;
        NSMutableDictionary *p = [[self readJSON:[dir stringByAppendingPathComponent:f]] mutableCopy];
        if (!p[@"id"] || !p[@"name"]) continue;
        p[@"_source"] = source;
        [out addObject:p];
    }
    [out sortUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) { return [a[@"name"] compare:b[@"name"]]; }];
    return out;
}

+ (NSArray<NSDictionary *> *)heroPresets {
    NSMutableArray *all = [NSMutableArray array];
    NSString *bundled = [NSBundle.mainBundle.bundlePath stringByAppendingPathComponent:@"zmf/presets"];
    [all addObjectsFromArray:[self presetsInDirectory:bundled source:@"bundled"]];
    [all addObjectsFromArray:[self presetsInDirectory:[self.aiDirectory stringByAppendingPathComponent:@"presets"] source:@"user"]];
    return all;
}

+ (NSString *)importPresetFromURL:(NSURL *)url error:(NSError **)error {
    BOOL scoped = [url startAccessingSecurityScopedResource];
    NSData *data = [NSData dataWithContentsOfURL:url];
    if (scoped) [url stopAccessingSecurityScopedResource];
    id obj = data ? [NSJSONSerialization JSONObjectWithData:data options:0 error:error] : nil;
    if (![obj isKindOfClass:NSDictionary.class] || ![obj[@"id"] isKindOfClass:NSString.class] || ![obj[@"name"] isKindOfClass:NSString.class]) {
        if (error && !*error) *error = [NSError errorWithDomain:@"ZMF" code:1 userInfo:@{NSLocalizedDescriptionKey: @"Not a HeroDNA preset (needs \"id\" and \"name\")."}];
        return nil;
    }
    NSString *safeId = [[obj[@"id"] componentsSeparatedByCharactersInSet:NSCharacterSet.alphanumericCharacterSet.invertedSet] componentsJoinedByString:@"_"];
    NSString *dir = [self.aiDirectory stringByAppendingPathComponent:@"presets"];
    [NSFileManager.defaultManager createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:nil error:nil];
    NSString *dest = [dir stringByAppendingPathComponent:[safeId stringByAppendingPathExtension:@"json"]];
    if (![data writeToFile:dest atomically:YES]) return nil;
    return obj[@"name"];
}

+ (NSArray<NSDictionary *> *)memoryFiles {
    NSString *dir = [self.aiDirectory stringByAppendingPathComponent:@"memory"];
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *f in [NSFileManager.defaultManager contentsOfDirectoryAtPath:dir error:nil]) {
        if (![f.pathExtension isEqualToString:@"json"]) continue;
        NSString *path = [dir stringByAppendingPathComponent:f];
        NSDictionary *m = [self readJSON:path];
        if (!m) continue;
        NSMutableDictionary *s = [NSMutableDictionary dictionary];
        s[@"path"] = path;
        s[@"world"] = m[@"worldName"] ?: f;
        s[@"stage"] = m[@"heroStage"] ?: @"origin";
        s[@"hero"] = m[@"activeHero"] ?: @"none";
        s[@"missions"] = @([m[@"completedMissions"] count]);
        s[@"structures"] = @([m[@"structures"] count]);
        s[@"activeMission"] = [m[@"activeMission"] isKindOfClass:NSDictionary.class] ? m[@"activeMission"][@"title"] : @"";
        s[@"base"] = [m[@"base"] isKindOfClass:NSDictionary.class] ? [NSString stringWithFormat:@"%@, %@, %@", m[@"base"][@"x"], m[@"base"][@"y"], m[@"base"][@"z"]] : @"not established";
        [out addObject:s];
    }
    return out;
}

+ (NSArray<NSString *> *)installedMods {
    NSString *dir = [self.currentGameDirectory stringByAppendingPathComponent:@"mods"];
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *f in [NSFileManager.defaultManager contentsOfDirectoryAtPath:dir error:nil])
        if ([f.pathExtension isEqualToString:@"jar"]) [out addObject:f];
    return [out sortedArrayUsingSelector:@selector(localizedCaseInsensitiveCompare:)];
}

+ (NSString *)bundledModPath {
    NSString *dir = [NSBundle.mainBundle.bundlePath stringByAppendingPathComponent:@"zmf/mods"];
    for (NSString *f in [NSFileManager.defaultManager contentsOfDirectoryAtPath:dir error:nil])
        if ([f hasPrefix:@"ZMF-LivingPlayer-AI"] && [f.pathExtension isEqualToString:@"jar"]) return [dir stringByAppendingPathComponent:f];
    return nil;
}

+ (NSString *)installBundledModIntoGameDir:(NSString *)gameDir versionId:(NSString *)versionId {
    if (versionId && [versionId rangeOfString:@"fabric" options:NSCaseInsensitiveSearch].location == NSNotFound) return nil;
    NSString *src = [self bundledModPath];
    if (!src) return nil;
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *mods = [gameDir stringByAppendingPathComponent:@"mods"];
    [fm createDirectoryAtPath:mods withIntermediateDirectories:YES attributes:nil error:nil];
    NSString *dest = [mods stringByAppendingPathComponent:src.lastPathComponent];
    if ([fm contentsEqualAtPath:src andPath:dest]) return nil;
    // Remove older copies of the AI mod so only one version is loaded.
    for (NSString *f in [fm contentsOfDirectoryAtPath:mods error:nil]) {
        if ([f hasPrefix:@"ZMF-LivingPlayer-AI"] || [f hasPrefix:@"zmf-livingplayer-ai"]) [fm removeItemAtPath:[mods stringByAppendingPathComponent:f] error:nil];
    }
    NSError *err;
    if (![fm copyItemAtPath:src toPath:dest error:&err]) return [NSString stringWithFormat:@"Could not install the AI mod: %@", err.localizedDescription];
    BOOL hasFabricApi = NO;
    for (NSString *f in [fm contentsOfDirectoryAtPath:mods error:nil]) if ([f hasPrefix:@"fabric-api"]) hasFabricApi = YES;
    return hasFabricApi ? @"ZMF LivingPlayer AI installed." : @"ZMF LivingPlayer AI installed. It also needs Fabric API: install it from Marvel AI > Mod Manager.";
}

@end
