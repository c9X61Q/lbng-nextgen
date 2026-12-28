import {getHashParams} from './util';

const hashParams = getHashParams();
const portParam = hashParams.get('port');
export const isStatic = hashParams.has('static');
// Companion limits the encoded image size. Keep HUD and panel positions in game pixels.
const sourceWidth = Number(hashParams.get("sourceWidth"));
export const renderScale = sourceWidth > window.innerWidth ? window.innerWidth / sourceWidth : 1;

export const REST_BASE = portParam
    ? `http://localhost:${portParam}`
    : window.location.origin;

export const WS_BASE = portParam
    ? `ws://localhost:${portParam}`
    : `ws://${window.location.host}`;
