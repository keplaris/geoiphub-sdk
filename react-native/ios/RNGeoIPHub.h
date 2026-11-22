#import <React/RCTBridgeModule.h>
#import <React/RCTEventEmitter.h>

#ifdef RCT_NEW_ARCH_ENABLED
#import <RNGeoIPHubSpec/RNGeoIPHubSpec.h>
@interface RNGeoIPHub : RCTEventEmitter <NativeGeoIPHubSpec>
#else
@interface RNGeoIPHub : RCTEventEmitter <RCTBridgeModule>
#endif
@end
