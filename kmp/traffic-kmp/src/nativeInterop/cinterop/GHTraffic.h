#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

__attribute__((weak_import))
__attribute__((objc_runtime_name("_TtC15GeoIPHubTraffic9GHTraffic")))
@interface GHTraffic : NSObject
+ (void)startWithAppKey:(NSString *)appKey options:(NSDictionary<NSString *, id> *)options;
+ (void)stop;
+ (void)setWrapperWithName:(NSString *)name version:(NSString *)version;
+ (NSDictionary<NSString *, id> *)decision;
+ (nullable NSString *)sessionId;
+ (void)checkWithAction:(NSString *)action nonce:(nullable NSString *)nonce timeoutMs:(NSInteger)timeoutMs completion:(void (^)(NSDictionary<NSString *, id> *))completion;
+ (void)identifyWithAccountId:(nullable NSString *)accountId;
+ (void)setConsent:(BOOL)granted;
+ (void)setModuleEnabled:(NSString *)module enabled:(BOOL)enabled;
+ (void)setLocation:(nullable NSDictionary<NSString *, id> *)location;
+ (NSDictionary<NSString *, NSString *> *)headersWithUrl:(NSString *)url method:(NSString *)method;
+ (void)linkTokenWithCompletion:(void (^)(NSString * _Nullable))completion;
+ (void)showBlockScreen;
+ (NSObject *)addListener:(void (^)(NSString *, NSDictionary<NSString *, id> *))block;
+ (void)removeListener:(NSObject *)token;
@end

NS_ASSUME_NONNULL_END
