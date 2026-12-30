import {
  canvas,
  circle,
  circleMarker,
  divIcon,
  Icon,
  latLngBounds,
  layerGroup,
  map,
  marker,
  polygon,
  polyline,
  tileLayer,
} from 'leaflet';
import iconRetinaUrl from 'leaflet/dist/images/marker-icon-2x.png';
import iconUrl from 'leaflet/dist/images/marker-icon.png';
import shadowUrl from 'leaflet/dist/images/marker-shadow.png';
import 'leaflet/dist/leaflet.css';

// Vite bundles marker images with hashed URLs; Leaflet defaults break in production (Docker).
Icon.Default.mergeOptions({
  iconUrl,
  iconRetinaUrl,
  shadowUrl,
});

export type LeafletApi = {
  canvas: typeof canvas;
  circle: typeof circle;
  circleMarker: typeof circleMarker;
  divIcon: typeof divIcon;
  latLngBounds: typeof latLngBounds;
  layerGroup: typeof layerGroup;
  map: typeof map;
  marker: typeof marker;
  polygon: typeof polygon;
  polyline: typeof polyline;
  tileLayer: typeof tileLayer;
};

const leafletApi: LeafletApi = {
  canvas,
  circle,
  circleMarker,
  divIcon,
  latLngBounds,
  layerGroup,
  map,
  marker,
  polygon,
  polyline,
  tileLayer,
};

/** Leaflet empaquetado localmente (evita CDN unpkg y avisos de Tracking Prevention). */
export async function loadLeaflet(): Promise<LeafletApi> {
  return leafletApi;
}
