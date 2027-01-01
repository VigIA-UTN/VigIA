const ESQUELETO_MIN_MS = 250; // lo mínimo que se ve: menos que eso es un parpadeo

/**
 * Para el `queryFn` de lo que se muestra con <Esqueleto>: los datos tardan al menos 250 ms, así no es un parpadeo.
 * Con `yaHayDatos` (refrescar, cambiar un filtro) no hay esqueleto a la vista y no espera.
 */
export async function conEsqueletoMinimo<T>(pedido: Promise<T>, yaHayDatos = false): Promise<T> {
    const [datos] = await Promise.all([pedido, yaHayDatos || new Promise(listo => setTimeout(listo, ESQUELETO_MIN_MS))]);
    return datos;
}
