// Minecraft: Marvel AI - Avengers Assemble dashboard (ZMF Technologies)
#import <UIKit/UIKit.h>

@interface ZMFDashboardViewController : UIViewController
/// YES when shown over a running game (from the in-game menu).
@property(nonatomic) BOOL presentedInGame;
- (NSString *)imageName;
@end
