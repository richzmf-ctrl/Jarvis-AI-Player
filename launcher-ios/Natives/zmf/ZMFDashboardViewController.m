#import "ZMFDashboardViewController.h"
#import "ZMFBridge.h"
#import "PLProfiles.h"
#import "utils.h"
#import "LauncherPreferences.h"
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#define ZMF_RED   [UIColor colorWithRed:0.69 green:0.07 blue:0.07 alpha:1]
#define ZMF_GOLD  [UIColor colorWithRed:0.91 green:0.70 blue:0.23 alpha:1]
#define ZMF_NAVY  [UIColor colorWithRed:0.06 green:0.09 blue:0.16 alpha:1]
#define ZMF_STEEL [UIColor colorWithRed:0.11 green:0.15 blue:0.24 alpha:1]

typedef NS_ENUM(NSInteger, ZMFTab) {
    ZMFTabPlay, ZMFTabCommand, ZMFTabHeroes, ZMFTabMissions, ZMFTabEquipment,
    ZMFTabPowerDNA, ZMFTabMods, ZMFTabMemory, ZMFTabPerformance, ZMFTabSettings, ZMFTabCount
};

static NSString *const kTabTitles[] = {
    @"Play", @"AI Command Center", @"Hero Presets", @"Active Missions", @"Equipment Analysis",
    @"PowerDNA", @"Mod Manager", @"AI Memory", @"Performance", @"App Settings"
};

@interface ZMFRow : NSObject
@property(nonatomic, copy) NSString *title, *detail;
@property(nonatomic) UIColor *color;
@property(nonatomic) BOOL checked, destructive;
@property(nonatomic, copy) void (^action)(void);
@property(nonatomic) UIView *accessory;
@end
@implementation ZMFRow
+ (instancetype)title:(NSString *)t detail:(NSString *)d action:(void (^)(void))a {
    ZMFRow *r = [ZMFRow new]; r.title = t; r.detail = d; r.action = a; return r;
}
@end

@interface ZMFSection : NSObject
@property(nonatomic, copy) NSString *header, *footer;
@property(nonatomic) NSMutableArray<ZMFRow *> *rows;
@end
@implementation ZMFSection
+ (instancetype)header:(NSString *)h { ZMFSection *s = [ZMFSection new]; s.header = h; s.rows = [NSMutableArray array]; return s; }
@end

@interface ZMFDashboardViewController () <UITableViewDataSource, UITableViewDelegate, UIDocumentPickerDelegate>
@property(nonatomic) UILabel *liveLabel;
@property(nonatomic) UIScrollView *tabScroll;
@property(nonatomic) NSMutableArray<UIButton *> *tabButtons;
@property(nonatomic) UITableView *table;
@property(nonatomic) NSArray<ZMFSection *> *sections;
@property(nonatomic) ZMFTab tab;
@property(nonatomic) NSTimer *timer;
@property(nonatomic) NSDictionary *status;
@property(nonatomic) NSMutableDictionary *config;
@property(nonatomic) NSMutableDictionary<NSString *, NSNumber *> *weights;
@end

@implementation ZMFDashboardViewController

- (instancetype)init {
    self = [super init];
    self.title = @"Marvel AI";
    return self;
}

- (NSString *)imageName { return @"shield.lefthalf.filled"; }

// MARK: - Layout

- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = ZMF_NAVY;
    // First open: set up the Marvel AI profile automatically (Fabric + Fabric API + runtime).
    if (![ZMFBridge isMarvelAISetUp]) {
        [ZMFBridge setupMarvelAIWithCompletion:^(BOOL ok, NSString *summary) {
            NSLog(@"[ZMF] Automatic setup %@:\n%@", ok ? @"done" : @"incomplete", summary);
            [self rebuildSections];
        }];
    }
    self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;

    UILabel *title = [UILabel new];
    title.text = @"MINECRAFT: MARVEL AI";
    title.font = [UIFont systemFontOfSize:22 weight:UIFontWeightHeavy];
    title.textColor = ZMF_GOLD;
    UILabel *subtitle = [UILabel new];
    subtitle.text = @"MULTIVERSE  ·  V0.1.2  ·  ZMF Technologies";
    subtitle.font = [UIFont systemFontOfSize:12 weight:UIFontWeightSemibold];
    subtitle.textColor = UIColor.lightGrayColor;
    self.liveLabel = [UILabel new];
    self.liveLabel.font = [UIFont monospacedSystemFontOfSize:12 weight:UIFontWeightMedium];
    self.liveLabel.textColor = UIColor.whiteColor;
    self.liveLabel.numberOfLines = 2;
    self.liveLabel.backgroundColor = ZMF_STEEL;
    self.liveLabel.layer.cornerRadius = 8;
    self.liveLabel.clipsToBounds = YES;

    self.tabScroll = [UIScrollView new];
    self.tabScroll.showsHorizontalScrollIndicator = NO;
    UIStackView *tabs = [UIStackView new];
    tabs.axis = UILayoutConstraintAxisHorizontal;
    tabs.spacing = 8;
    tabs.translatesAutoresizingMaskIntoConstraints = NO;
    self.tabButtons = [NSMutableArray array];
    for (NSInteger i = 0; i < ZMFTabCount; i++) {
        UIButton *b = [UIButton buttonWithType:UIButtonTypeSystem];
        [b setTitle:kTabTitles[i] forState:UIControlStateNormal];
        b.titleLabel.font = [UIFont systemFontOfSize:14 weight:UIFontWeightBold];
        b.contentEdgeInsets = UIEdgeInsetsMake(6, 12, 6, 12);
        b.layer.cornerRadius = 14;
        b.tag = i;
        [b addTarget:self action:@selector(tabTapped:) forControlEvents:UIControlEventTouchUpInside];
        [tabs addArrangedSubview:b];
        [self.tabButtons addObject:b];
    }
    [self.tabScroll addSubview:tabs];

    self.table = [[UITableView alloc] initWithFrame:CGRectZero style:UITableViewStyleInsetGrouped];
    self.table.dataSource = self;
    self.table.delegate = self;
    self.table.backgroundColor = UIColor.clearColor;

    UIStackView *v = [[UIStackView alloc] initWithArrangedSubviews:@[title, subtitle, self.liveLabel, self.tabScroll, self.table]];
    v.axis = UILayoutConstraintAxisVertical;
    v.spacing = 6;
    [v setCustomSpacing:10 afterView:self.liveLabel];
    v.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:v];
    UILayoutGuide *g = self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [v.topAnchor constraintEqualToAnchor:g.topAnchor constant:8],
        [v.leadingAnchor constraintEqualToAnchor:g.leadingAnchor constant:12],
        [v.trailingAnchor constraintEqualToAnchor:g.trailingAnchor constant:-12],
        [v.bottomAnchor constraintEqualToAnchor:g.bottomAnchor],
        [self.tabScroll.heightAnchor constraintEqualToConstant:34],
        [self.liveLabel.heightAnchor constraintGreaterThanOrEqualToConstant:40],
        [tabs.leadingAnchor constraintEqualToAnchor:self.tabScroll.contentLayoutGuide.leadingAnchor],
        [tabs.trailingAnchor constraintEqualToAnchor:self.tabScroll.contentLayoutGuide.trailingAnchor],
        [tabs.topAnchor constraintEqualToAnchor:self.tabScroll.contentLayoutGuide.topAnchor],
        [tabs.bottomAnchor constraintEqualToAnchor:self.tabScroll.contentLayoutGuide.bottomAnchor],
        [tabs.heightAnchor constraintEqualToAnchor:self.tabScroll.frameLayoutGuide.heightAnchor],
    ]];
    if (self.presentedInGame) {
        self.navigationItem.rightBarButtonItem = [[UIBarButtonItem alloc] initWithBarButtonSystemItem:UIBarButtonSystemItemDone target:self action:@selector(close)];
    }
    self.tab = self.presentedInGame ? ZMFTabCommand : ZMFTabPlay;
    [self reload];
}

- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    self.timer = [NSTimer scheduledTimerWithTimeInterval:1.0 repeats:YES block:^(NSTimer *t) { [self refreshLive]; }];
    [self reload];
}

- (void)viewWillDisappear:(BOOL)animated {
    [super viewWillDisappear:animated];
    [self.timer invalidate];
}

- (void)close { [self dismissViewControllerAnimated:YES completion:nil]; }

- (void)tabTapped:(UIButton *)b { self.tab = b.tag; [self reload]; }

- (BOOL)gameRunning { return [ZMFBridge statusAge] < 5 && [self.status[@"inWorld"] boolValue]; }

- (void)refreshLive {
    self.status = [ZMFBridge readStatus];
    NSDictionary *s = self.status;
    if (!s) {
        self.liveLabel.text = @"  Game not started yet. Launch a Fabric 26.4 profile to activate the AI.";
    } else if (![self gameRunning]) {
        self.liveLabel.text = [NSString stringWithFormat:@"  Not in a world · mode %@ · hero %@", [s[@"mode"] lowercaseString], s[@"hero"] ?: @"none"];
    } else {
        self.liveLabel.text = [NSString stringWithFormat:@"  %@ · %@ · ♥ %.0f  food %@  armor %@ · %@ FPS\n  %@",
            [s[@"mode"] lowercaseString], s[@"hero"] ?: @"no hero", [s[@"health"] doubleValue], s[@"food"], s[@"armor"], s[@"fps"], s[@"status"] ?: @""];
    }
    if (self.tab == ZMFTabMissions || self.tab == ZMFTabCommand || self.tab == ZMFTabEquipment) [self rebuildSections];
}

- (void)reload {
    self.config = [ZMFBridge readConfig];
    self.weights = [self.config[@"weights"] mutableCopy];
    for (UIButton *b in self.tabButtons) {
        BOOL sel = b.tag == self.tab;
        b.backgroundColor = sel ? ZMF_RED : ZMF_STEEL;
        [b setTitleColor:sel ? UIColor.whiteColor : ZMF_GOLD forState:UIControlStateNormal];
    }
    [self refreshLive];
    [self rebuildSections];
}

- (void)rebuildSections {
    switch (self.tab) {
        case ZMFTabPlay: self.sections = [self playSections]; break;
        case ZMFTabCommand: self.sections = [self commandSections]; break;
        case ZMFTabHeroes: self.sections = [self heroSections]; break;
        case ZMFTabMissions: self.sections = [self missionSections]; break;
        case ZMFTabEquipment: self.sections = [self equipmentSections]; break;
        case ZMFTabPowerDNA: self.sections = [self powerSections]; break;
        case ZMFTabMods: self.sections = [self modSections]; break;
        case ZMFTabMemory: self.sections = [self memorySections]; break;
        case ZMFTabPerformance: self.sections = [self performanceSections]; break;
        case ZMFTabSettings: self.sections = [self settingsSections]; break;
        default: self.sections = @[];
    }
    [self.table reloadData];
}

// MARK: - Helpers

- (void)toast:(NSString *)msg {
    UIAlertController *a = [UIAlertController alertControllerWithTitle:nil message:msg preferredStyle:UIAlertControllerStyleAlert];
    [self presentViewController:a animated:YES completion:nil];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(1.2 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{ [a dismissViewControllerAnimated:YES completion:nil]; });
}

- (void)send:(NSDictionary *)cmd note:(NSString *)note {
    [ZMFBridge sendCommand:cmd];
    [self toast:[self gameRunning] ? note : [note stringByAppendingString:@"\n(Queued - runs when the game starts.)"]];
}

- (void)saveConfig { self.config[@"weights"] = self.weights; [ZMFBridge writeConfig:self.config]; }

- (void)activityInto:(ZMFSection *)sec limit:(NSInteger)limit {
    NSArray *act = self.status[@"activity"];
    if (act.count == 0) { [sec.rows addObject:[ZMFRow title:@"No AI activity recorded yet" detail:nil action:nil]]; return; }
    NSInteger n = 0;
    for (NSDictionary *e in act) { // newest first
        if (n++ >= limit) break;
        ZMFRow *r = [ZMFRow title:e[@"m"] detail:[e[@"c"] uppercaseString] action:nil];
        [sec.rows addObject:r];
    }
}

// MARK: - Tabs

- (NSArray *)playSections {
    ZMFSection *p = [ZMFSection header:@"Ready to launch"];
    NSString *profile = PLProfiles.current.selectedProfileName ?: @"(none)";
    NSString *version = PLProfiles.current.selectedProfile[@"lastVersionId"] ?: @"?";
    [p.rows addObject:[ZMFRow title:@"Selected profile" detail:[NSString stringWithFormat:@"%@ · %@", profile, version] action:nil]];
    BOOL fabric = [version rangeOfString:@"fabric" options:NSCaseInsensitiveSearch].location != NSNotFound;
    NSArray *mods = [ZMFBridge installedMods];
    BOOL aiMod = NO, api = NO, multiverse = NO;
    for (NSString *m in mods) { NSString *l = m.lowercaseString; if ([l hasPrefix:@"zmf-livingplayer-ai"] || [l hasPrefix:@"zmf-marvel-runtime"]) aiMod = YES; if ([l hasPrefix:@"zmf-multiverse"]) multiverse = YES; if ([m hasPrefix:@"fabric-api"]) api = YES; }
    ZMFRow *setup = [ZMFRow title:(fabric && aiMod && api && multiverse) ? @"Marvel AI + Multiverse are set up ✓ (tap to repair/update)" : @"ONE-TAP SETUP: Minecraft 26.4.1 + Fabric + Marvel Runtime + Multiverse"
        detail:@"Creates the \"Marvel AI\" profile, downloads Fabric loader + Fabric API and installs the runtime. Minecraft itself downloads from Mojang when you tap Play." action:^{
        [self toast:@"Setting up Marvel AI…"];
        [ZMFBridge setupMarvelAIWithCompletion:^(BOOL ok, NSString *summary) {
            UIAlertController *a = [UIAlertController alertControllerWithTitle:ok ? @"Marvel AI is ready" : @"Setup incomplete" message:summary preferredStyle:UIAlertControllerStyleAlert];
            [a addAction:[UIAlertAction actionWithTitle:@"OK" style:UIAlertActionStyleDefault handler:nil]];
            [self dismissViewControllerAnimated:NO completion:nil];
            [self presentViewController:a animated:YES completion:nil];
            [self rebuildSections];
        }];
    }];
    setup.color = ZMF_GOLD;
    [p.rows insertObject:setup atIndex:0];
    [p.rows addObject:[ZMFRow title:@"Fabric loader" detail:fabric ? @"Yes" : @"No - use One-tap setup above" action:nil]];
    [p.rows addObject:[ZMFRow title:@"ZMF Marvel Runtime" detail:aiMod ? @"Installed" : ([ZMFBridge bundledModPath] ? @"Installed automatically at launch" : @"Not bundled in this build") action:nil]];
    [p.rows addObject:[ZMFRow title:@"Fabric API" detail:api ? @"Installed" : @"Missing - use One-tap setup above" action:nil]];
    BOOL jit = isJITEnabled(false);
    BOOL troll = getEntitlementValue(@"jb.pmap_cs.custom_trust");
    BOOL stik = [UIApplication.sharedApplication canOpenURL:[NSURL URLWithString:@"stikjit://"]];
    BOOL side = [UIApplication.sharedApplication canOpenURL:[NSURL URLWithString:@"sidestore://"]];
    NSString *jitDetail = jit ? @"Enabled for this session" :
        troll ? @"TrollStore: enabled automatically when you tap Play" :
        stik ? @"StikDebug found: enabled automatically when you tap Play (a few seconds)" :
        side ? @"SideStore found: it opens when you tap Play" :
        @"No JIT helper found. iOS does not let apps enable JIT for themselves: install StikDebug once (see INSTALLATION.md), then it is automatic.";
    [p.rows addObject:[ZMFRow title:@"JIT" detail:jitDetail action:nil]];
    [p.rows addObject:[ZMFRow title:@"JIT setup guide (one time, about 5 minutes)" detail:@"What you need and why it can't be inside the app" action:^{ [self showJITGuide]; }]];
    ZMFRow *play = [ZMFRow title:@"Open launcher to Play" detail:@"Uses your Microsoft account and owned copy of Minecraft" action:^{
        UIViewController *menu = [(UINavigationController *)self.splitViewController.viewControllers.firstObject viewControllers].firstObject;
        if ([menu respondsToSelector:@selector(tableView:didSelectRowAtIndexPath:)])
            [(id<UITableViewDelegate>)menu tableView:[(UITableViewController *)menu tableView] didSelectRowAtIndexPath:[NSIndexPath indexPathForRow:2 inSection:0]];
    }];
    play.color = ZMF_GOLD;
    [p.rows addObject:play];
    ZMFSection *how = [ZMFSection header:@"How it works"];
    how.footer = @"The AI runs inside Minecraft as a Fabric mod and plays with your own character using the same controls you use. Nothing is sent to a server and no paid AI service is used. When iOS suspends or closes the app, the game and the AI stop; missions are saved and can be resumed next time.";
    [how.rows addObject:[ZMFRow title:@"In game: K = AI prompt · J = emergency stop · N = mode · H = HUD" detail:nil action:nil]];
    [how.rows addObject:[ZMFRow title:@"Or type /zmf <request> or @ai <request> in chat" detail:nil action:nil]];
    return @[p, how];
}

- (NSArray *)commandSections {
    ZMFSection *stop = [ZMFSection header:@"Safety"];
    ZMFRow *e = [ZMFRow title:@"EMERGENCY STOP" detail:@"Cancels every AI action and returns full control" action:^{ [self send:@{@"cmd": @"stop"} note:@"Emergency stop sent"]; }];
    e.destructive = YES;
    [stop.rows addObject:e];
    [stop.rows addObject:[ZMFRow title:@"Resume saved mission" detail:nil action:^{ [self send:@{@"cmd": @"resume"} note:@"Resume requested"]; }]];

    ZMFSection *modes = [ZMFSection header:@"Control mode"];
    NSArray *ids = @[@"MANUAL", @"ASSISTANT", @"SHARED", @"AUTONOMOUS", @"CINEMATIC"];
    NSArray *desc = @[@"You play. The AI only observes and remembers.", @"You play. The AI recommends actions and gear.",
                      @"The AI performs the tasks you ask for; you keep control in between.",
                      @"The AI controls your character and sets its own hero goals.", @"Autonomous play with a third-person camera to watch."];
    NSString *cur = [self.status[@"mode"] ?: self.config[@"mode"] uppercaseString];
    for (NSInteger i = 0; i < ids.count; i++) {
        NSString *m = ids[i];
        ZMFRow *r = [ZMFRow title:m.capitalizedString detail:desc[i] action:^{
            self.config[@"mode"] = m; [self saveConfig];
            [self send:@{@"cmd": @"mode", @"mode": m} note:[@"Mode: " stringByAppendingString:m.lowercaseString]];
            [self rebuildSections];
        }];
        r.checked = [cur isEqualToString:m];
        [modes.rows addObject:r];
    }
    modes.footer = @"Touching the movement controls or the camera instantly pauses the AI. It resumes after 5 seconds without input.";

    ZMFSection *prompt = [ZMFSection header:@"Give the AI a mission"];
    ZMFRow *custom = [ZMFRow title:@"Type a request…" detail:nil action:^{ [self askPrompt]; }];
    custom.color = ZMF_GOLD;
    [prompt.rows addObject:custom];
    NSArray *examples = @[@"Become Black Widow", @"Become Iron Man", @"Become Captain America", @"Become Thor", @"Become Hulk", @"Become Hawkeye",
                          @"Assemble the Avengers", @"Build Stark Tower", @"Build the Avengers Training Facility", @"Get me the best armor available",
                          @"Gather supplies for a long journey", @"Prepare to fight the Ender Dragon", @"Find a village and set up a base nearby",
                          @"Survive the night", @"Surprise me"];
    for (NSString *ex in examples) [prompt.rows addObject:[ZMFRow title:ex detail:nil action:^{ [self send:@{@"cmd": @"prompt", @"text": ex} note:[@"Sent: " stringByAppendingString:ex]]; }]];

    ZMFSection *feed = [ZMFSection header:@"Live activity"];
    [self activityInto:feed limit:8];
    return @[stop, modes, prompt, feed];
}

- (void)askPrompt {
    UIAlertController *a = [UIAlertController alertControllerWithTitle:@"Command the AI" message:@"e.g. \"get me diamond armor\", \"build Asgard Palace\", \"become Thor and protect the village\"" preferredStyle:UIAlertControllerStyleAlert];
    [a addTextFieldWithConfigurationHandler:^(UITextField *f) { f.placeholder = @"Your request"; }];
    [a addAction:[UIAlertAction actionWithTitle:@"Cancel" style:UIAlertActionStyleCancel handler:nil]];
    [a addAction:[UIAlertAction actionWithTitle:@"Send" style:UIAlertActionStyleDefault handler:^(UIAlertAction *x) {
        NSString *t = [a.textFields.firstObject.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceCharacterSet];
        if (t.length) [self send:@{@"cmd": @"prompt", @"text": t} note:[@"Sent: " stringByAppendingString:t]];
    }]];
    [self presentViewController:a animated:YES completion:nil];
}

- (NSArray *)heroSections {
    ZMFSection *list = [ZMFSection header:@"Heroes"];
    NSString *active = self.status[@"hero"] ?: self.config[@"activeHero"];
    for (NSDictionary *p in [ZMFBridge heroPresets]) {
        NSString *d = [NSString stringWithFormat:@"%@ · %@ · %@ · HQ: %@", p[@"character"] ?: p[@"name"], p[@"alignment"] ?: @"hero",
                       p[@"_source"], ([p[@"headquarters"] isKindOfClass:NSDictionary.class] ? p[@"headquarters"][@"name"] : @"-")];
        ZMFRow *r = [ZMFRow title:p[@"name"] detail:d action:^{ [self showHero:p]; }];
        r.checked = [active isEqualToString:p[@"id"]];
        [list.rows addObject:r];
    }
    list.footer = @"Presets are versioned HeroDNA JSON files. Bundled presets ship with the app; your own live in zmf-ai/presets.";
    ZMFSection *imp = [ZMFSection header:@"Custom heroes"];
    [imp.rows addObject:[ZMFRow title:@"Import a preset (.json)…" detail:@"Custom heroes, villains, combined inspirations" action:^{
        UIDocumentPickerViewController *pick = [[UIDocumentPickerViewController alloc] initForOpeningContentTypes:@[UTTypeJSON]];
        pick.delegate = self;
        [self presentViewController:pick animated:YES completion:nil];
    }]];
    return @[list, imp];
}

- (void)showHero:(NSDictionary *)p {
    NSMutableString *m = [NSMutableString stringWithFormat:@"%@\n\n", p[@"description"] ?: @""];
    for (NSDictionary *ab in p[@"abilities"]) [m appendFormat:@"• %@\n", ab[@"name"]];
    if ([p[@"limitations"] count]) [m appendFormat:@"\nLimitations:\n%@", [p[@"limitations"] componentsJoinedByString:@"\n"]];
    UIAlertController *a = [UIAlertController alertControllerWithTitle:p[@"name"] message:m preferredStyle:UIAlertControllerStyleAlert];
    [a addAction:[UIAlertAction actionWithTitle:@"Set active hero" style:UIAlertActionStyleDefault handler:^(UIAlertAction *x) {
        self.config[@"activeHero"] = p[@"id"]; [self saveConfig];
        [self send:@{@"cmd": @"hero", @"hero": p[@"id"]} note:[NSString stringWithFormat:@"Active hero: %@", p[@"name"]]];
        [self rebuildSections];
    }]];
    [a addAction:[UIAlertAction actionWithTitle:[NSString stringWithFormat:@"Become %@ (start mission)", p[@"name"]] style:UIAlertActionStyleDefault handler:^(UIAlertAction *x) {
        [self send:@{@"cmd": @"prompt", @"text": [@"become " stringByAppendingString:p[@"name"]]} note:@"Hero mission sent"];
    }]];
    [a addAction:[UIAlertAction actionWithTitle:@"Close" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:a animated:YES completion:nil];
}

- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    NSError *err;
    NSString *name = [ZMFBridge importPresetFromURL:urls.firstObject error:&err];
    [self toast:name ? [NSString stringWithFormat:@"Imported %@. Restart the world to load it.", name] : (err.localizedDescription ?: @"Import failed")];
    [self rebuildSections];
}

- (NSArray *)missionSections {
    NSDictionary *s = self.status;
    ZMFSection *m = [ZMFSection header:@"Current mission"];
    if (s[@"mission"]) {
        [m.rows addObject:[ZMFRow title:s[@"mission"] detail:[NSString stringWithFormat:@"%.0f%% complete · stage %@", [s[@"missionProgress"] doubleValue] * 100, s[@"heroStage"] ?: @"-"] action:nil]];
        [m.rows addObject:[ZMFRow title:@"Objective" detail:s[@"objective"] action:nil]];
        [m.rows addObject:[ZMFRow title:@"Doing now" detail:s[@"status"] action:nil]];
        ZMFRow *cancel = [ZMFRow title:@"Stop this mission" detail:nil action:^{ [self send:@{@"cmd": @"stop"} note:@"Stopped"]; }];
        cancel.destructive = YES;
        [m.rows addObject:cancel];
    } else {
        [m.rows addObject:[ZMFRow title:@"No active mission" detail:@"Use the AI Command Center to start one" action:nil]];
    }
    if (![self gameRunning]) m.footer = @"The game is not running, so nothing is progressing. Saved missions resume when you return to the world.";
    ZMFSection *feed = [ZMFSection header:@"Activity feed"];
    [self activityInto:feed limit:30];
    return @[m, feed];
}

- (NSArray *)equipmentSections {
    NSDictionary *l = self.status[@"loadout"];
    ZMFSection *sec = [ZMFSection header:l ? [NSString stringWithFormat:@"Best equipment for %@", l[@"hero"]] : @"Equipment analysis"];
    if (!l) {
        [sec.rows addObject:[ZMFRow title:@"Choose a hero and enter a world" detail:@"PowerDNA analyses every installed item from the live registry" action:nil]];
        return @[sec];
    }
    for (NSDictionary *slot in l[@"slots"]) {
        NSString *state = [slot[@"owned"] boolValue] ? @"owned" : ([slot[@"feasible"] boolValue] ? @"obtainable" : @"not obtainable");
        [sec.rows addObject:[ZMFRow title:[NSString stringWithFormat:@"%@: %@", slot[@"slot"], slot[@"item"]]
                                    detail:[NSString stringWithFormat:@"score %.0f%% · %@ · %@", [slot[@"score"] doubleValue] * 100, state, slot[@"reason"] ?: @""] action:nil]];
    }
    ZMFSection *ab = [ZMFSection header:@"Abilities"];
    for (NSDictionary *c in l[@"coverage"]) [ab.rows addObject:[ZMFRow title:c[@"ability"] detail:c[@"status"] action:nil]];
    ZMFSection *un = [ZMFSection header:@"Unavailable in this mod set"];
    for (NSString *u in l[@"unavailable"]) [un.rows addObject:[ZMFRow title:u detail:nil action:nil]];
    if (un.rows.count == 0) [un.rows addObject:[ZMFRow title:@"Nothing reported" detail:nil action:nil]];
    un.footer = @"Abilities that no installed item provides are listed here instead of being faked.";
    return @[sec, ab, un];
}

- (NSArray *)powerSections {
    ZMFSection *w = [ZMFSection header:@"Scoring weights"];
    NSArray *keys = @[@"abilitySimilarity", @"effectiveness", @"obtainability", @"compatibility", @"resourceEfficiency", @"visualSimilarity"];
    NSArray *names = @[@"Ability similarity", @"Gameplay effectiveness", @"Obtainability", @"Mod compatibility", @"Resource efficiency", @"Visual similarity"];
    double total = 0; for (NSString *k in keys) total += [self.weights[k] doubleValue];
    for (NSInteger i = 0; i < keys.count; i++) {
        NSString *k = keys[i];
        ZMFRow *r = [ZMFRow title:names[i] detail:[NSString stringWithFormat:@"%.0f%%", total > 0 ? [self.weights[k] doubleValue] / total * 100 : 0] action:nil];
        UISlider *s = [[UISlider alloc] initWithFrame:CGRectMake(0, 0, 150, 30)];
        s.minimumValue = 0; s.maximumValue = 1; s.value = [self.weights[k] floatValue];
        s.minimumTrackTintColor = ZMF_RED;
        s.accessibilityIdentifier = k;
        [s addTarget:self action:@selector(weightChanged:) forControlEvents:UIControlEventValueChanged];
        [s addTarget:self action:@selector(weightCommitted:) forControlEvents:UIControlEventTouchUpInside | UIControlEventTouchUpOutside];
        r.accessory = s;
        [w.rows addObject:r];
    }
    [w.rows addObject:[ZMFRow title:@"Reset to defaults (35/25/15/10/10/5)" detail:nil action:^{
        self.weights = @{@"abilitySimilarity": @0.35, @"effectiveness": @0.25, @"obtainability": @0.15, @"compatibility": @0.10, @"resourceEfficiency": @0.10, @"visualSimilarity": @0.05}.mutableCopy;
        [self weightCommitted:nil];
    }]];
    w.footer = @"Weights are normalised to 100%. They decide which real items best match each hero ability.";
    return @[w];
}

- (void)weightChanged:(UISlider *)s { self.weights[s.accessibilityIdentifier] = @(round(s.value * 100) / 100); }
- (void)weightCommitted:(UISlider *)s {
    [self saveConfig];
    NSMutableDictionary *cmd = [@{@"cmd": @"weights"} mutableCopy];
    [cmd addEntriesFromDictionary:self.weights];
    [ZMFBridge sendCommand:cmd];
    [self rebuildSections];
}

- (NSArray *)modSections {
    ZMFSection *inst = [ZMFSection header:@"Mods in this profile"];
    for (NSString *m in [ZMFBridge installedMods]) [inst.rows addObject:[ZMFRow title:m detail:nil action:nil]];
    if (inst.rows.count == 0) [inst.rows addObject:[ZMFRow title:@"No mods installed" detail:nil action:nil]];
    inst.footer = @"ModDNA rebuilds the equipment database automatically when this list changes.";
    ZMFSection *act = [ZMFSection header:@"Install"];
    [act.rows addObject:[ZMFRow title:@"Install ZMF Marvel Runtime into this profile" detail:nil action:^{
        NSString *r = [ZMFBridge installBundledModIntoGameDir:[ZMFBridge currentGameDirectory] versionId:nil];
        [self toast:r ?: @"Already up to date"]; [self rebuildSections];
    }]];
    [act.rows addObject:[ZMFRow title:@"Download Fabric API for 26.4.1 (Modrinth)" detail:nil action:^{ [self downloadFabricApi]; }]];
    return @[inst, act];
}

- (void)downloadFabricApi {
    NSString *q = @"https://api.modrinth.com/v2/project/fabric-api/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%2226.4.1%22%5D";
    [self toast:@"Contacting Modrinth…"];
    [[NSURLSession.sharedSession dataTaskWithURL:[NSURL URLWithString:q] completionHandler:^(NSData *data, NSURLResponse *resp, NSError *err) {
        NSArray *versions = data ? [NSJSONSerialization JSONObjectWithData:data options:0 error:nil] : nil;
        NSDictionary *file = [versions isKindOfClass:NSArray.class] && versions.count ? [versions.firstObject[@"files"] firstObject] : nil;
        if (!file) { dispatch_async(dispatch_get_main_queue(), ^{ [self toast:@"No Fabric API build for 26.4.1 found"]; }); return; }
        [[NSURLSession.sharedSession downloadTaskWithURL:[NSURL URLWithString:file[@"url"]] completionHandler:^(NSURL *loc, NSURLResponse *r2, NSError *e2) {
            NSString *mods = [[ZMFBridge currentGameDirectory] stringByAppendingPathComponent:@"mods"];
            [NSFileManager.defaultManager createDirectoryAtPath:mods withIntermediateDirectories:YES attributes:nil error:nil];
            NSString *dest = [mods stringByAppendingPathComponent:file[@"filename"]];
            [NSFileManager.defaultManager removeItemAtPath:dest error:nil];
            BOOL ok = loc && [NSFileManager.defaultManager moveItemAtURL:loc toURL:[NSURL fileURLWithPath:dest] error:nil];
            dispatch_async(dispatch_get_main_queue(), ^{ [self toast:ok ? [@"Installed " stringByAppendingString:file[@"filename"]] : @"Download failed"]; [self rebuildSections]; });
        }] resume];
    }] resume];
}

- (NSArray *)memorySections {
    ZMFSection *sec = [ZMFSection header:@"Saved AI memory per world"];
    for (NSDictionary *m in [ZMFBridge memoryFiles]) {
        NSString *d = [NSString stringWithFormat:@"stage %@ · hero %@ · base %@ · %@ missions · %@ structures%@", m[@"stage"], m[@"hero"], m[@"base"],
                       m[@"missions"], m[@"structures"], [m[@"activeMission"] length] ? [@" · unfinished: " stringByAppendingString:m[@"activeMission"]] : @""];
        ZMFRow *r = [ZMFRow title:m[@"world"] detail:d action:^{
            UIAlertController *a = [UIAlertController alertControllerWithTitle:@"Forget this world?" message:@"The AI loses its saved missions, base location and resource knowledge for this world." preferredStyle:UIAlertControllerStyleAlert];
            [a addAction:[UIAlertAction actionWithTitle:@"Cancel" style:UIAlertActionStyleCancel handler:nil]];
            [a addAction:[UIAlertAction actionWithTitle:@"Delete memory" style:UIAlertActionStyleDestructive handler:^(UIAlertAction *x) {
                [NSFileManager.defaultManager removeItemAtPath:m[@"path"] error:nil]; [self rebuildSections];
            }]];
            [self presentViewController:a animated:YES completion:nil];
        }];
        [sec.rows addObject:r];
    }
    if (sec.rows.count == 0) [sec.rows addObject:[ZMFRow title:@"No memory yet" detail:@"Memory is created the first time you open a world with the AI mod" action:nil]];
    sec.footer = @"Memory is saved when you leave a world, when missions change and every few minutes.";
    return @[sec];
}

- (NSArray *)performanceSections {
    ZMFSection *sec = [ZMFSection header:@"AI performance mode"];
    NSArray *ids = @[@"EFFICIENCY", @"BALANCED", @"ADVANCED", @"ADAPTIVE"];
    NSArray *desc = @[@"Plans every 5 s, short paths, small task queue, status updates every 3 s. Best battery life.",
                      @"Plans every 2 s, medium path search. Recommended for iPhone 16 Pro.",
                      @"Plans every second, long path search, larger queue. Uses an on-device language model if one is installed (none ships in V0.1.2).",
                      @"Starts from Balanced and scales down automatically when FPS, free memory, battery or thermal state drop."];
    NSString *cur = self.config[@"performanceMode"];
    for (NSInteger i = 0; i < ids.count; i++) {
        NSString *m = ids[i];
        ZMFRow *r = [ZMFRow title:m.capitalizedString detail:desc[i] action:^{
            self.config[@"performanceMode"] = m; [self saveConfig];
            [self send:@{@"cmd": @"perf", @"mode": m} note:[@"Performance: " stringByAppendingString:m.lowercaseString]];
            [self rebuildSections];
        }];
        r.checked = [cur isEqualToString:m];
        [sec.rows addObject:r];
    }
    sec.footer = @"The AI never speeds up the game clock; it only changes how much thinking it does per second.";
    UIDevice.currentDevice.batteryMonitoringEnabled = YES;
    NSProcessInfoThermalState th = NSProcessInfo.processInfo.thermalState;
    [ZMFBridge sendCommand:@{@"cmd": @"device", @"battery": @(MAX(0, UIDevice.currentDevice.batteryLevel)),
                             @"charging": @(UIDevice.currentDevice.batteryState == UIDeviceBatteryStateCharging || UIDevice.currentDevice.batteryState == UIDeviceBatteryStateFull),
                             @"thermal": @((int)th)}];
    ZMFSection *dev = [ZMFSection header:@"Device"];
    [dev.rows addObject:[ZMFRow title:@"Battery" detail:UIDevice.currentDevice.batteryLevel < 0 ? @"unknown" : [NSString stringWithFormat:@"%.0f%%", UIDevice.currentDevice.batteryLevel * 100] action:nil]];
    [dev.rows addObject:[ZMFRow title:@"Thermal state" detail:@[@"nominal", @"fair", @"serious", @"critical"][MIN(3, (int)th)] action:nil]];
    [dev.rows addObject:[ZMFRow title:@"Game FPS" detail:self.status[@"fps"] ? [self.status[@"fps"] description] : @"-" action:nil]];
    return @[sec, dev];
}

- (NSArray *)settingsSections {
    ZMFSection *ui = [ZMFSection header:@"In-game"];
    ZMFRow *hud = [ZMFRow title:@"Show AI HUD" detail:nil action:nil];
    UISwitch *sw = [UISwitch new];
    sw.on = [self.config[@"showHud"] boolValue];
    sw.onTintColor = ZMF_RED;
    [sw addTarget:self action:@selector(hudToggled:) forControlEvents:UIControlEventValueChanged];
    hud.accessory = sw;
    [ui.rows addObject:hud];
    [ui.rows addObject:[ZMFRow title:@"On-device language model" detail:@"Not bundled in V0.1.2 - the built-in PromptDNA parser understands requests offline" action:nil]];
    ZMFSection *srv = [ZMFSection header:@"Servers allowed to use AI control"];
    for (NSString *s in self.config[@"permittedServers"]) {
        [srv.rows addObject:[ZMFRow title:s detail:@"Tap to revoke" action:^{
            NSMutableArray *a = [self.config[@"permittedServers"] mutableCopy]; [a removeObject:s];
            self.config[@"permittedServers"] = a; [self saveConfig]; [self rebuildSections];
        }]];
    }
    if (srv.rows.count == 0) [srv.rows addObject:[ZMFRow title:@"None - AI control works in singleplayer" detail:nil action:nil]];
    srv.footer = @"Only allow servers you own or whose rules permit automated play (/zmf permit in game). The AI never sends server commands and does not bypass anti-cheat.";
    ZMFSection *about = [ZMFSection header:@"About"];
    [about.rows addObject:[ZMFRow title:@"Minecraft: Marvel AI V0.1.2 — Multiverse" detail:@"ZMF Technologies · founder Zachary Froelicher" action:nil]];
    [about.rows addObject:[ZMFRow title:@"Based on Zenith Launcher v1.0.3 (GPL-3.0)" detail:@"PojavLauncher / Amethyst lineage" action:nil]];
    [about.rows addObject:[ZMFRow title:@"Unofficial fan project" detail:@"Not affiliated with Mojang, Microsoft or Marvel. Minecraft must be owned." action:nil]];
    return @[ui, srv, about];
}

- (void)hudToggled:(UISwitch *)s { self.config[@"showHud"] = @(s.on); [self saveConfig]; }

// MARK: - Table

- (NSInteger)numberOfSectionsInTableView:(UITableView *)tableView { return self.sections.count; }
- (NSInteger)tableView:(UITableView *)tableView numberOfRowsInSection:(NSInteger)section { return self.sections[section].rows.count; }
- (NSString *)tableView:(UITableView *)tableView titleForHeaderInSection:(NSInteger)section { return self.sections[section].header; }
- (NSString *)tableView:(UITableView *)tableView titleForFooterInSection:(NSInteger)section { return self.sections[section].footer; }

- (UITableViewCell *)tableView:(UITableView *)tableView cellForRowAtIndexPath:(NSIndexPath *)indexPath {
    UITableViewCell *cell = [tableView dequeueReusableCellWithIdentifier:@"zmf"];
    if (!cell) cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleSubtitle reuseIdentifier:@"zmf"];
    ZMFRow *r = self.sections[indexPath.section].rows[indexPath.row];
    cell.backgroundColor = ZMF_STEEL;
    cell.textLabel.text = r.title;
    cell.textLabel.numberOfLines = 0;
    cell.textLabel.font = [UIFont systemFontOfSize:15 weight:r.destructive ? UIFontWeightHeavy : UIFontWeightSemibold];
    cell.textLabel.textColor = r.destructive ? UIColor.systemRedColor : (r.color ?: UIColor.whiteColor);
    cell.detailTextLabel.text = r.detail;
    cell.detailTextLabel.numberOfLines = 0;
    cell.detailTextLabel.textColor = UIColor.lightGrayColor;
    cell.accessoryView = r.accessory;
    cell.accessoryType = r.checked ? UITableViewCellAccessoryCheckmark : UITableViewCellAccessoryNone;
    cell.tintColor = ZMF_GOLD;
    cell.selectionStyle = r.action ? UITableViewCellSelectionStyleDefault : UITableViewCellSelectionStyleNone;
    return cell;
}

- (void)tableView:(UITableView *)tableView didSelectRowAtIndexPath:(NSIndexPath *)indexPath {
    [tableView deselectRowAtIndexPath:indexPath animated:YES];
    ZMFRow *r = self.sections[indexPath.section].rows[indexPath.row];
    if (r.action) r.action();
}


- (void)showJITGuide {
    NSString *m =
        @"iOS only enables JIT when a separate debugger process attaches to the game. On iOS 26 with newer chips the debugger must stay attached for the whole session. An app cannot be its own debugger, so no app can contain its own JIT - including this one.\n\n"
        @"One-time setup:\n"
        @"1. On your own Windows PC or Mac, connect the iPhone by USB, tap Trust, and run JitterbugPair (Windows) or idevicepair (Mac). It writes a pairing file for your phone. A cloud PC cannot do this step: it has no USB connection to your phone, and the phone must approve the computer.\n"
        @"2. Send that pairing file to your phone (AirDrop, Files or e-mail). Treat it like a password: it grants access to your device. Never share it.\n"
        @"3. Install StikDebug and LocalDevVPN, import the pairing file into StikDebug once, and turn LocalDevVPN on.\n\n"
        @"After that, tap Play here: Marvel AI asks StikDebug to attach, and the game starts by itself within seconds. No computer is needed again unless you reset the phone or reinstall iOS.\n\n"
        @"TrollStore users: install the .tipa and JIT is fully automatic.";
    UIAlertController *a = [UIAlertController alertControllerWithTitle:@"Enabling JIT" message:m preferredStyle:UIAlertControllerStyleAlert];
    if ([UIApplication.sharedApplication canOpenURL:[NSURL URLWithString:@"stikjit://"]])
        [a addAction:[UIAlertAction actionWithTitle:@"Open StikDebug" style:UIAlertActionStyleDefault handler:^(UIAlertAction *x) {
            [UIApplication.sharedApplication openURL:[NSURL URLWithString:@"stikjit://"] options:@{} completionHandler:nil]; }]];
    [a addAction:[UIAlertAction actionWithTitle:@"OK" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:a animated:YES completion:nil];
}

@end
