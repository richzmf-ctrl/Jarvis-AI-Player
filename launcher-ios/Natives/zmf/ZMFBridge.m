#import "ZMFBridge.h"
#import "LauncherPreferences.h"
#import "PLProfiles.h"
#import "utils.h"

extern NSMutableArray<NSDictionary *> *localVersionList;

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
        if (([f hasPrefix:@"ZMF-Marvel-Runtime"] || [f hasPrefix:@"ZMF-LivingPlayer-AI"]) && [f.pathExtension isEqualToString:@"jar"]) return [dir stringByAppendingPathComponent:f];
    return nil;
}

+ (NSString *)installBundledModIntoGameDir:(NSString *)gameDir versionId:(NSString *)versionId {
    if (versionId && [versionId rangeOfString:@"fabric" options:NSCaseInsensitiveSearch].location == NSNotFound) return nil;
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *bundle = [NSBundle.mainBundle.bundlePath stringByAppendingPathComponent:@"zmf/mods"];
    NSString *mods = [gameDir stringByAppendingPathComponent:@"mods"];
    [fm createDirectoryAtPath:mods withIntermediateDirectories:YES attributes:nil error:nil];
    // Each bundled ZMF jar (the runtime and the Multiverse addon) replaces only older copies of itself.
    NSDictionary<NSString *, NSArray<NSString *> *> *families = @{
        @"ZMF-Marvel-Runtime": @[@"ZMF-LivingPlayer-AI", @"zmf-livingplayer-ai", @"ZMF-Marvel-Runtime", @"zmf-marvel-runtime"],
        @"ZMF-Multiverse": @[@"ZMF-Multiverse", @"zmf-multiverse"]};
    NSMutableArray *installed = [NSMutableArray array];
    for (NSString *f in [fm contentsOfDirectoryAtPath:bundle error:nil]) {
        if (![f.pathExtension isEqualToString:@"jar"]) continue;
        NSArray *old = nil;
        for (NSString *k in families) if ([f hasPrefix:k]) old = families[k];
        if (!old) continue;
        NSString *src = [bundle stringByAppendingPathComponent:f], *dest = [mods stringByAppendingPathComponent:f];
        if ([fm contentsEqualAtPath:src andPath:dest]) continue;
        for (NSString *m in [fm contentsOfDirectoryAtPath:mods error:nil])
            for (NSString *pre in old) if ([m hasPrefix:pre]) { [fm removeItemAtPath:[mods stringByAppendingPathComponent:m] error:nil]; break; }
        NSError *err;
        if (![fm copyItemAtPath:src toPath:dest error:&err]) return [NSString stringWithFormat:@"Could not install %@: %@", f, err.localizedDescription];
        [installed addObject:[f hasPrefix:@"ZMF-Multiverse"] ? @"ZMF Multiverse" : @"ZMF Marvel Runtime"];
    }
    if (installed.count == 0) return nil;
    BOOL hasFabricApi = NO;
    for (NSString *f in [fm contentsOfDirectoryAtPath:mods error:nil]) if ([f hasPrefix:@"fabric-api"]) hasFabricApi = YES;
    NSString *what = [installed componentsJoinedByString:@" and "];
    return hasFabricApi ? [what stringByAppendingString:@" installed."] : [what stringByAppendingString:@" installed. Fabric API is also needed: tap Marvel AI > Play > One-tap setup."];
}

+ (NSString *)targetMinecraftVersion { return @"26.4.1"; }

+ (BOOL)isMarvelAISetUp { return [NSUserDefaults.standardUserDefaults boolForKey:@"zmf.setup.v012"]; }

+ (nullable id)fetchJSON:(NSString *)url error:(NSString **)error {
    // Synchronous helper for the background setup queue; retries transient failures twice.
    for (int attempt = 0; attempt < 3; attempt++) {
        __block NSData *data = nil; __block NSError *err = nil; __block NSInteger code = 0;
        dispatch_semaphore_t sem = dispatch_semaphore_create(0);
        NSMutableURLRequest *req = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:url]];
        [req setValue:@"ZMF-Marvel-AI-Launcher/0.1.2" forHTTPHeaderField:@"User-Agent"];
        [[NSURLSession.sharedSession dataTaskWithRequest:req completionHandler:^(NSData *d, NSURLResponse *r, NSError *e) {
            data = d; err = e; code = [(NSHTTPURLResponse *)r statusCode]; dispatch_semaphore_signal(sem);
        }] resume];
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
        if (data && code == 200) {
            id obj = [NSJSONSerialization JSONObjectWithData:data options:NSJSONReadingMutableContainers error:nil];
            if (obj) return obj;
        }
        if (error) *error = err ? [NSString stringWithFormat:@"%@ (%@ %ld)", err.localizedDescription, err.domain, (long)err.code] : [NSString stringWithFormat:@"HTTP %ld from %@", (long)code, [NSURL URLWithString:url].host];
        [NSThread sleepForTimeInterval:attempt + 1];
    }
    return nil;
}

+ (void)setupMarvelAIWithCompletion:(void (^)(BOOL ok, NSString *summary))completion {
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        NSMutableArray<NSString *> *log = [NSMutableArray new];
        BOOL ok = YES;
        NSString *mc = [self targetMinecraftVersion];
        NSFileManager *fm = NSFileManager.defaultManager;
        NSString *err = nil;

        // 1. Fabric loader profile (version JSON only; Minecraft itself is downloaded from Mojang
        //    by the launcher at first launch, after your account is checked).
        NSArray *loaders = [self fetchJSON:[NSString stringWithFormat:@"https://meta.fabricmc.net/v2/versions/loader/%@", mc] error:&err];
        NSString *loader = [loaders isKindOfClass:NSArray.class] && loaders.count ? loaders.firstObject[@"loader"][@"version"] : nil;
        NSString *versionId = nil;
        if (!loader) {
            ok = NO; [log addObject:[NSString stringWithFormat:@"Fabric loader for %@: not available (%@)", mc, err ?: @"empty list"]];
        } else {
            NSDictionary *profile = [self fetchJSON:[NSString stringWithFormat:@"https://meta.fabricmc.net/v2/versions/loader/%@/%@/profile/json", mc, loader] error:&err];
            versionId = profile[@"id"];
            if (!versionId) {
                ok = NO; [log addObject:[NSString stringWithFormat:@"Fabric profile download failed: %@", err]];
            } else {
                NSString *jsonPath = [NSString stringWithFormat:@"%1$s/versions/%2$@/%2$@.json", getenv("POJAV_GAME_DIR"), versionId];
                [fm createDirectoryAtPath:jsonPath.stringByDeletingLastPathComponent withIntermediateDirectories:YES attributes:nil error:nil];
                NSData *d = [NSJSONSerialization dataWithJSONObject:profile options:NSJSONWritingPrettyPrinted error:nil];
                if (![d writeToFile:jsonPath atomically:YES]) { ok = NO; [log addObject:@"Could not save the Fabric profile"]; versionId = nil; }
                else [log addObject:[NSString stringWithFormat:@"Fabric loader %@ for Minecraft %@", loader, mc]];
            }
        }

        // 2. Launcher profile "Marvel AI" (own game directory so other profiles are untouched).
        if (versionId) {
            dispatch_sync(dispatch_get_main_queue(), ^{
                PLProfiles *profiles = PLProfiles.current;
                NSMutableDictionary *p = [profiles.profiles[@"Marvel AI"] mutableCopy] ?: [NSMutableDictionary new];
                p[@"name"] = @"Marvel AI";
                p[@"lastVersionId"] = versionId;
                p[@"gameDir"] = @"./custom_gamedir/marvel-ai";
                profiles.profiles[@"Marvel AI"] = p;
                profiles.selectedProfileName = @"Marvel AI";
                [profiles save];
                if (localVersionList && ![[localVersionList valueForKey:@"id"] containsObject:versionId])
                    [localVersionList addObject:@{@"id": versionId, @"type": @"custom"}];
            });
            [log addObject:@"Profile \"Marvel AI\" created and selected"];
        }

        NSString *gameDir = [self currentGameDirectory];
        NSString *mods = [gameDir stringByAppendingPathComponent:@"mods"];
        [fm createDirectoryAtPath:mods withIntermediateDirectories:YES attributes:nil error:nil];

        // 3. Fabric API (Modrinth) for the target version.
        BOOL hasApi = NO;
        for (NSString *f in [fm contentsOfDirectoryAtPath:mods error:nil]) if ([f hasPrefix:@"fabric-api"]) hasApi = YES;
        if (hasApi) {
            [log addObject:@"Fabric API already installed"];
        } else {
            NSString *q = [NSString stringWithFormat:@"https://api.modrinth.com/v2/project/fabric-api/version?loaders=%%5B%%22fabric%%22%%5D&game_versions=%%5B%%22%@%%22%%5D", mc];
            NSArray *versions = [self fetchJSON:q error:&err];
            NSDictionary *file = [versions isKindOfClass:NSArray.class] && versions.count ? [versions.firstObject[@"files"] firstObject] : nil;
            if (!file) {
                ok = NO; [log addObject:[NSString stringWithFormat:@"Fabric API for %@: not found (%@)", mc, err ?: @"no build"]];
            } else {
                __block NSURL *loc = nil; __block NSError *e2 = nil;
                dispatch_semaphore_t sem = dispatch_semaphore_create(0);
                [[NSURLSession.sharedSession downloadTaskWithURL:[NSURL URLWithString:file[@"url"]] completionHandler:^(NSURL *l, NSURLResponse *r, NSError *e) {
                    if (l) {
                        NSURL *tmp = [NSURL fileURLWithPath:[NSTemporaryDirectory() stringByAppendingPathComponent:file[@"filename"]]];
                        [fm removeItemAtURL:tmp error:nil];
                        if ([fm moveItemAtURL:l toURL:tmp error:nil]) loc = tmp;
                    }
                    e2 = e; dispatch_semaphore_signal(sem);
                }] resume];
                dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
                NSString *dest = [mods stringByAppendingPathComponent:file[@"filename"]];
                [fm removeItemAtPath:dest error:nil];
                if (loc && [fm moveItemAtURL:loc toURL:[NSURL fileURLWithPath:dest] error:nil]) {
                    [log addObject:[@"Installed " stringByAppendingString:file[@"filename"]]];
                } else {
                    ok = NO; [log addObject:[NSString stringWithFormat:@"Fabric API download failed: %@", e2.localizedDescription ?: @"unknown error"]];
                }
            }
        }

        // 4. The bundled Marvel runtime and the Multiverse addon.
        NSString *r = [self installBundledModIntoGameDir:gameDir versionId:nil];
        if (![self bundledModPath]) { ok = NO; [log addObject:@"This build does not contain the runtime jar"]; }
        else [log addObject:r ?: @"Marvel runtime and Multiverse addon already up to date"];

        if (ok) [NSUserDefaults.standardUserDefaults setBool:YES forKey:@"zmf.setup.v012"];
        [log addObject:ok ? @"Ready: tap Play. The first launch downloads Minecraft from Mojang (your account must own the game)." : @"Some steps failed - tap the setup row again to retry."];
        dispatch_async(dispatch_get_main_queue(), ^{ completion(ok, [log componentsJoinedByString:@"\n"]); });
    });
}

@end
