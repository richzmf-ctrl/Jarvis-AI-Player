// Minecraft: Marvel AI - ZMF Technologies
// Speaks AI character chat lines with the device's built-in voices (AVSpeechSynthesizer).
// The Fabric runtime appends lines to <gameDir>/zmf-ai/speech.jsonl; nothing leaves the device.
#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

@interface ZMFSpeech : NSObject
+ (instancetype)shared;
/// Starts following speech.jsonl in the given game directory (only new lines are spoken).
- (void)startWithGameDirectory:(NSString *)gameDir;
- (void)stop;
@end

NS_ASSUME_NONNULL_END
