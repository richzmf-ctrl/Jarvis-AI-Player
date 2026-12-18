// Minecraft: Marvel AI - ZMF Technologies
#import "ZMFSpeech.h"
#import <AVFoundation/AVFoundation.h>

@interface ZMFSpeech ()
@property(nonatomic, strong) AVSpeechSynthesizer *synth;
@property(nonatomic, strong) NSTimer *timer;
@property(nonatomic, copy) NSString *path;
@property(nonatomic) unsigned long long offset;
@end

@implementation ZMFSpeech

+ (instancetype)shared {
    static ZMFSpeech *s;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ s = [ZMFSpeech new]; });
    return s;
}

- (void)startWithGameDirectory:(NSString *)gameDir {
    [self stop];
    self.synth = self.synth ?: [AVSpeechSynthesizer new];
    self.path = [[gameDir stringByAppendingPathComponent:@"zmf-ai"] stringByAppendingPathComponent:@"speech.jsonl"];
    // Start at the end of the file: only lines written during this session are spoken.
    NSDictionary *attrs = [NSFileManager.defaultManager attributesOfItemAtPath:self.path error:nil];
    self.offset = attrs ? [attrs fileSize] : 0;
    self.timer = [NSTimer scheduledTimerWithTimeInterval:1.0 target:self selector:@selector(poll) userInfo:nil repeats:YES];
}

- (void)stop {
    [self.timer invalidate];
    self.timer = nil;
}

- (void)poll {
    NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:self.path];
    if (!h) return;
    unsigned long long size = [h seekToEndOfFile];
    if (size < self.offset) self.offset = 0; // file was rotated by the runtime
    if (size == self.offset) { [h closeFile]; return; }
    [h seekToFileOffset:self.offset];
    NSData *data = [h readDataToEndOfFile];
    [h closeFile];
    self.offset = size;
    NSString *text = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
    for (NSString *line in [text componentsSeparatedByString:@"\n"]) {
        if (line.length == 0) continue;
        NSDictionary *m = [NSJSONSerialization JSONObjectWithData:[line dataUsingEncoding:NSUTF8StringEncoding] options:0 error:nil];
        if (![m isKindOfClass:NSDictionary.class] || ![m[@"text"] isKindOfClass:NSString.class]) continue;
        AVSpeechUtterance *u = [AVSpeechUtterance speechUtteranceWithString:m[@"text"]];
        NSString *lang = [m[@"language"] isKindOfClass:NSString.class] ? m[@"language"] : @"en-US";
        u.voice = [AVSpeechSynthesisVoice voiceWithLanguage:lang];
        float pitch = [m[@"pitch"] respondsToSelector:@selector(floatValue)] ? [m[@"pitch"] floatValue] : 1.0f;
        float rate = [m[@"rate"] respondsToSelector:@selector(floatValue)] ? [m[@"rate"] floatValue] : 0.5f;
        u.pitchMultiplier = MAX(0.5f, MIN(2.0f, pitch));
        u.rate = MAX(AVSpeechUtteranceMinimumSpeechRate, MIN(AVSpeechUtteranceMaximumSpeechRate, rate));
        [self.synth speakUtterance:u];
    }
}

@end
