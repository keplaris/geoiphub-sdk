import { registerRootComponent } from 'expo';
import GeoIPHub from '@geoiphub/traffic-react-native';
import App from '../bare/src/App';

GeoIPHub.start('ak_test_xxxxxxxxxxxxxxxxxxxxxxxx');

registerRootComponent(App);
