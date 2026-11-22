#import "RNGeoIPHub.h"

#if __has_include(<GeoIPHubTrafficReactNative/GeoIPHubTrafficReactNative-Swift.h>)
#import <GeoIPHubTrafficReactNative/GeoIPHubTrafficReactNative-Swift.h>
#else
#import "GeoIPHubTrafficReactNative-Swift.h"
#endif

static NSDictionary *GHFailOpenCheck(NSString *message)
{
  return @{
    @"action" : @"allow",
    @"decided" : [NSNull null],
    @"verdict" : [NSNull null],
    @"mode" : @"monitor",
    @"score" : [NSNull null],
    @"scamRisk" : @"none",
    @"agent" : @"none",
    @"reasons" : @[],
    @"token" : [NSNull null],
    @"tokenExpiresAtMs" : [NSNull null],
    @"sessionId" : [NSNull null],
    @"failOpen" : @YES,
    @"error" : @{@"code" : @"internal", @"message" : message ?: @"", @"retryable" : @NO},
  };
}

@implementation RNGeoIPHub {
  RNGeoIPHubImpl *_impl;
  BOOL _hasListeners;
}

RCT_EXPORT_MODULE(GeoIPHub)

+ (BOOL)requiresMainQueueSetup
{
  return NO;
}

- (instancetype)init
{
  if (self = [super init]) {
    __weak RNGeoIPHub *weakSelf = self;
    _impl = [[RNGeoIPHubImpl alloc] initWithEmitter:^(NSString *name, NSDictionary<NSString *, id> *payload) {
      RNGeoIPHub *strongSelf = weakSelf;
      if (strongSelf != nil && strongSelf->_hasListeners) {
        [strongSelf sendEventWithName:name body:payload];
      }
    }];
  }
  return self;
}

- (NSArray<NSString *> *)supportedEvents
{
  NSString *p = RNGeoIPHubImpl.eventPrefix;
  return @[
    [p stringByAppendingString:@"sessionStarted"],
    [p stringByAppendingString:@"decision"],
    [p stringByAppendingString:@"blocked"],
    [p stringByAppendingString:@"checkCompleted"],
    [p stringByAppendingString:@"error"],
  ];
}

- (void)startObserving
{
  _hasListeners = YES;
}

- (void)stopObserving
{
  _hasListeners = NO;
}

- (void)invalidate
{
  [_impl invalidate];
  [super invalidate];
}

RCT_EXPORT_METHOD(start:(NSString *)appKey
                  options:(NSDictionary *)options
                  wrapperName:(NSString *)wrapperName
                  wrapperVersion:(NSString *)wrapperVersion)
{
  @try {
    [_impl start:appKey options:options ?: @{} wrapperName:wrapperName wrapperVersion:wrapperVersion];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(stop)
{
  @try {
    [_impl stop];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(getDecision:(RCTPromiseResolveBlock)resolve reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    resolve([_impl decision]);
  } @catch (NSException *e) {
    resolve(@{
      @"state" : @"allow",
      @"enforced" : @NO,
      @"decided" : [NSNull null],
      @"mode" : @"monitor",
      @"verdict" : [NSNull null],
      @"failOpen" : @YES,
      @"error" : @{@"code" : @"internal", @"message" : e.reason ?: @"", @"retryable" : @NO},
    });
  }
}

RCT_EXPORT_METHOD(getSessionId:(RCTPromiseResolveBlock)resolve reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    resolve([_impl sessionId]);
  } @catch (NSException *e) {
    resolve(nil);
  }
}

RCT_EXPORT_METHOD(check:(NSString *)action
                  nonce:(NSString *)nonce
                  timeoutMs:(double)timeoutMs
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    [_impl check:action nonce:nonce timeoutMs:timeoutMs completion:^(NSDictionary<NSString *, id> *result) {
      resolve(result);
    }];
  } @catch (NSException *e) {
    resolve(GHFailOpenCheck(e.reason));
  }
}

RCT_EXPORT_METHOD(identify:(NSString *)accountId)
{
  @try {
    [_impl identify:accountId];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(accountHash:(NSString *)appKey
                  accountId:(NSString *)accountId
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    resolve([_impl accountHash:appKey accountId:accountId]);
  } @catch (NSException *e) {
    resolve(@"");
  }
}

RCT_EXPORT_METHOD(setConsent:(BOOL)granted)
{
  @try {
    [_impl setConsent:granted];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(setModuleEnabled:(NSString *)module enabled:(BOOL)enabled)
{
  @try {
    [_impl setModuleEnabled:module enabled:enabled];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(setLocation:(NSDictionary *)location)
{
  @try {
    [_impl setLocation:location];
  } @catch (NSException *e) {
  }
}

RCT_EXPORT_METHOD(headers:(NSString *)url
                  method:(NSString *)method
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    resolve([_impl headers:url method:method]);
  } @catch (NSException *e) {
    resolve(@{});
  }
}

RCT_EXPORT_METHOD(linkToken:(RCTPromiseResolveBlock)resolve reject:(RCTPromiseRejectBlock)reject)
{
  @try {
    [_impl linkToken:^(NSString *token) {
      resolve(token);
    }];
  } @catch (NSException *e) {
    resolve(nil);
  }
}

RCT_EXPORT_METHOD(showBlockScreen)
{
  @try {
    [_impl showBlockScreen];
  } @catch (NSException *e) {
  }
}

#ifdef RCT_NEW_ARCH_ENABLED
- (std::shared_ptr<facebook::react::TurboModule>)getTurboModule:
    (const facebook::react::ObjCTurboModule::InitParams &)params
{
  return std::make_shared<facebook::react::NativeGeoIPHubSpecJSI>(params);
}
#endif

@end
