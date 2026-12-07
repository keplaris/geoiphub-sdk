require 'json'

package = JSON.parse(File.read(File.join(__dir__, 'package.json')))
vendor = File.join(__dir__, 'ios', 'Vendor')

Pod::Spec.new do |s|
  s.name = 'GeoiphubTrafficCapacitor'
  s.version = package['version']
  s.summary = package['description']
  s.license = package['license']
  s.homepage = package['homepage']
  s.author = package['author']
  s.source = { :git => package['repository']['url'], :tag => s.version.to_s }
  s.ios.deployment_target = '15.0'
  s.swift_version = '5.9'
  s.dependency 'Capacitor'
  s.frameworks = 'CoreLocation'
  s.source_files = 'ios/Sources/GeoIPHubPlugin/**/*.swift', 'ios/Vendor/GeoIPHubTraffic/**/*.{swift,h,m}'
  s.resource_bundles = { 'GeoIPHubTraffic' => ['ios/Vendor/GeoIPHubTraffic/PrivacyInfo.xcprivacy'] }
  s.pod_target_xcconfig = { 'SWIFT_OPTIMIZATION_LEVEL[config=Release]' => '-Osize' }
  if File.exist?(File.join(vendor, 'GeoIPHubIntegrity.xcframework'))
    s.vendored_frameworks = 'ios/Vendor/GeoIPHubIntegrity.xcframework'
  end
end
