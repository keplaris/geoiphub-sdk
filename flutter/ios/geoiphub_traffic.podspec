Pod::Spec.new do |s|
  s.name             = 'geoiphub_traffic'
  s.version          = '0.9.0'
  s.summary          = 'GeoIPHub traffic protection for Flutter apps.'
  s.description      = 'Flutter plugin over the GeoIPHub iOS SDK 0.9.0.'
  s.homepage         = 'https://geoiphub.com'
  s.license          = { :type => 'Apache-2.0', :file => '../LICENSE' }
  s.author           = { 'GeoIPHub' => 'sdk@geoiphub.com' }
  s.source           = { :path => '.' }
  s.platform         = :ios, '15.0'
  s.swift_version    = '5.9'
  s.dependency 'Flutter'
  s.frameworks       = 'CoreLocation', 'UIKit'
  s.source_files     = 'geoiphub_traffic/Sources/geoiphub_traffic/**/*.swift', 'GeoIPHubTrafficVendor/**/*.swift'
  s.resource_bundles = { 'GeoIPHubTraffic_Privacy' => ['GeoIPHubTrafficVendor/PrivacyInfo.xcprivacy'] }
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES', 'SWIFT_OPTIMIZATION_LEVEL[config=Release]' => '-Osize' }
  if File.exist?(File.join(__dir__, 'GeoIPHubIntegrity.xcframework'))
    s.vendored_frameworks = 'GeoIPHubIntegrity.xcframework'
  end
end
