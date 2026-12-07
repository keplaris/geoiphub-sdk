require "json"

package = JSON.parse(File.read(File.join(__dir__, "package.json")))
integrity = File.join(__dir__, "ios", "Frameworks", "GeoIPHubIntegrity.xcframework")

Pod::Spec.new do |s|
  s.name         = "GeoIPHubTrafficReactNative"
  s.version      = package["version"]
  s.summary      = "GeoIPHub app SDK for React Native and Expo"
  s.homepage     = package["homepage"]
  s.license      = { :type => "Apache-2.0" }
  s.authors      = "GeoIPHub"
  s.platforms    = { :ios => "15.0" }
  s.source       = { :git => "https://github.com/keplaris/geoiphub-sdk.git", :tag => s.version.to_s }
  s.swift_version = "5.9"

  s.source_files = "ios/*.{h,m,mm,swift}", "ios/GeoIPHubTraffic/**/*.swift"
  s.resource_bundles = { "GeoIPHubTrafficPrivacy" => ["ios/GeoIPHubTraffic/PrivacyInfo.xcprivacy"] }
  s.frameworks = "Foundation", "UIKit", "CoreLocation"
  s.pod_target_xcconfig = { "DEFINES_MODULE" => "YES", "SWIFT_OPTIMIZATION_LEVEL[config=Release]" => "-Osize" }

  if File.exist?(integrity)
    s.vendored_frameworks = "ios/Frameworks/GeoIPHubIntegrity.xcframework"
  end

  unless Dir.exist?(File.join(__dir__, "ios", "GeoIPHubTraffic"))
    Pod::UI.warn "GeoIPHubTrafficReactNative: ios/GeoIPHubTraffic is missing. Run `npm run vendor:ios` in the package (published packages already contain it)."
  end

  install_modules_dependencies(s)
end
