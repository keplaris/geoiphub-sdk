import { AppRegistry } from 'react-native';
import GeoIPHub from '@geoiphub/traffic-react-native';
import App from './src/App';

GeoIPHub.start('ak_test_xxxxxxxxxxxxxxxxxxxxxxxx', {
  inline: { hosts: ['api.example.com'] },
  logLevel: 'debug',
});

AppRegistry.registerComponent('GeoIPHubExample', () => App);
