package es.ua.sd.wm.apicentral.web;

/** Respuesta de error en JSON. La lee el Front, por eso el texto va en castellano. */
record ErrorResponse(String error) {
}
