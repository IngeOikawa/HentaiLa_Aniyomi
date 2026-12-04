<div align="center">
  <img src="assets/banner.png" alt="Banner de HentaiLa para Aniyomi" width="100%" />

  <p>
    <img src="assets/hentaila-logo.png" alt="Logotipo de HentaiLa" width="56" height="56" />
    &nbsp;&nbsp;&nbsp;
    <img src="assets/aniyomi-logo.png" alt="Logotipo de Aniyomi" width="56" height="56" />
  </p>

  <h1>HentaiLa para Aniyomi</h1>
  <p>
    <strong>Extensión de HentaiLa para Aniyomi con filtros avanzados de combinación de géneros AND (Y) y OR (O).</strong>
  </p>

  <p>
    <a href="https://github.com/IngeOikawa/extension/releases/tag/hentaila-latest">
      <img src="https://img.shields.io/badge/Descargar_APK-GitHub_Releases-2563eb?style=for-the-badge&logo=android&logoColor=white" alt="Descargar APK" />
    </a>
    <a href="https://github.com/IngeOikawa/extension/actions">
      <img src="https://img.shields.io/badge/Compilación-GitHub_Actions-16a34a?style=for-the-badge&logo=githubactions&logoColor=white" alt="GitHub Actions" />
    </a>
  </p>
</div>

---

## ¿Qué es este proyecto?

Este repositorio mantiene una modificación de la extensión de **HentaiLa** para **Aniyomi**, diseñada para ampliar las posibilidades de búsqueda y filtrado del catálogo mediante la incorporación de dos modos para combinar múltiples géneros:

- **OR (O):** muestra publicaciones que contienen **al menos uno** de los géneros seleccionados.
- **AND (Y):** muestra exclusivamente publicaciones que contienen **todos** los géneros seleccionados simultáneamente.

El modo **OR (O)** se mantiene como comportamiento predeterminado para conservar la compatibilidad original de la extensión, mientras que el modo **AND (Y)** añade un nivel de filtrado más específico.

---

## ¿Por qué surgió este proyecto?

El proyecto nació a partir de una limitación identificada al utilizar los filtros de géneros de HentaiLa desde Aniyomi: al seleccionar varios géneros al mismo tiempo, el catálogo combinaba los filtros únicamente mediante una condición **OR (O)**.

Como resultado, aparecían publicaciones que coincidían con solo uno de los géneros elegidos, dificultando encontrar títulos que cumplieran todos los criterios deseados. Por ejemplo, al seleccionar **Anal** y **Casadas**, el catálogo devolvía publicaciones que tenían Anal, publicaciones que tenían Casadas y publicaciones que tenían ambos.

A partir de esa necesidad práctica se investigó el funcionamiento de los parámetros de búsqueda de HentaiLa y la información disponible en las fichas individuales de cada serie. Se comprobó que el catálogo no ofrecía una combinación AND nativa mediante sus parámetros de consulta, pero que las fichas individuales sí permitían consultar los géneros asociados a cada publicación. Con esa base se implementó una solución de filtrado dentro de la extensión que verifica los géneros y aplica la condición AND de forma eficiente, ofreciendo al usuario mayor control y precisión en sus búsquedas.

---

## Características principales

1. **Selección múltiple de géneros:** permite marcar varios géneros simultáneamente desde el panel de filtros.
2. **Modo de combinación OR (O):** devuelve publicaciones que coinciden con cualquiera de los géneros elegidos.
3. **Modo de combinación AND (Y):** devuelve únicamente publicaciones que cumplen todos los géneros seleccionados.
4. **Conservación del comportamiento original mediante OR:** OR permanece como opción predeterminada sin eliminar filtros existentes.
5. **Verificación de los géneros individuales:** consulta los géneros reales de cada publicación cuando es necesario confirmar la intersección.
6. **Estrategia híbrida de filtrado:** elige automáticamente entre cruzar páginas del catálogo por género o consultar fichas individuales según qué ruta requiera menos peticiones.
7. **Control de solicitudes simultáneas:** limita la concurrencia de peticiones HTTP para mantener la estabilidad.
8. **Sistema de caché en memoria:** evita consultas repetitivas tanto de géneros por serie como de resultados AND recientes.
9. **Paginación coherente de resultados:** entrega páginas uniformes de resultados ya filtrados.
10. **Prevención de publicaciones duplicadas:** elimina duplicados al combinar o paginar resultados.
11. **Compilación automatizada del APK mediante GitHub Actions:** genera el instalador Android directamente en la nube sin requerir configuración local.

---

## ¿Cómo funcionan los filtros AND y OR?

Desde el menú de filtros de la extensión en Aniyomi, el usuario dispone del selector **Combinar géneros** (`OR (O)` / `AND (Y)`) junto a la lista de **Géneros** de selección múltiple, pudiendo alternar entre ambos modos en cualquier momento.

| Modo | Funcionamiento | Resultado |
|---|---|---|
| **OR (O)** | Basta con que una publicación tenga al menos uno de los géneros seleccionados. | Resultados más amplios. |
| **AND (Y)** | La publicación debe contener todos los géneros seleccionados. | Resultados más específicos. |

### Ejemplo práctico

Supongamos que se seleccionan los géneros:

- `Anal`
- `Casadas`
- `Milfs`

- En **modo OR (O)**: se mostrarán publicaciones que tengan `Anal`, `Casadas`, `Milfs` o cualquier combinación de ellos.
- En **modo AND (Y)**: únicamente se mostrarán publicaciones que incluyan **los tres géneros simultáneamente**.

---

## ¿Cómo se implementó?

Durante el desarrollo se analizó el comportamiento de los parámetros de búsqueda del catálogo de HentaiLa y se comprobó que el sitio evalúa múltiples parámetros `genre` con lógica **OR** y no dispone de un parámetro nativo para consultas **AND**. Asimismo, se verificó que los endpoints de cada ficha individual exponen la lista completa de géneros asociados a la publicación.

A partir de estos hallazgos, se modificó el archivo [`Hentaila.kt`](anime-extensions-master/src/es/hentaila/src/eu/kanade/tachiyomi/animeextension/es/hentaila/Hentaila.kt) de la extensión para:

- Reemplazar el selector único de género por un grupo de casillas (`GenreFilter`) y añadir el selector de modo (`GenreModeFilter`).
- Delegar al comportamiento nativo del catálogo cuando el modo es **OR (O)**, cuando hay 0 o 1 género seleccionado o cuando se realiza una búsqueda por texto.
- Aplicar una estrategia híbrida de filtrado **AND (Y)** con concurrencia controlada, caché en memoria y paginación coherente cuando se seleccionan dos o más géneros en modo AND.

---

## Descarga e instalación

- **Repositorio:** https://github.com/IngeOikawa/extension
- **GitHub Releases (descarga directa):** https://github.com/IngeOikawa/extension/releases

### Pasos para instalar en Android / Aniyomi

1. Entra al repositorio de GitHub: https://github.com/IngeOikawa/extension.
2. Accede a la sección **Releases**: https://github.com/IngeOikawa/extension/releases.
3. Abre la publicación más reciente (por ejemplo, **HentaiLa (Debug APK)**).
4. Localiza el apartado **Assets** al final de la publicación.
5. Descarga el archivo APK (`aniyomi-es.hentaila-v14.50-debug.apk`).
6. Abre el archivo `.apk` descargado desde tu dispositivo Android.
7. Autoriza la instalación desde orígenes desconocidos si el sistema operativo lo solicita.
8. Completa la instalación de la aplicación en Android.
9. Abre **Aniyomi** y comprueba en la sección de extensiones que **Hentaila** aparece disponible.

> **Advertencia:** Para instalar la extensión en Android debes descargar **únicamente el archivo `.apk`**. No descargues los archivos `Source code (zip)` ni `Source code (tar.gz)` para instalar, ya que contienen el código fuente del proyecto y no son instaladores. La extensión se instala como APK en Android y no de forma automática desde dentro de Aniyomi.

---

## Explicación de los Assets de GitHub Releases

Cada publicación en **GitHub Releases** incluye tres archivos dentro de **Assets**:

1. **`aniyomi-es.hentaila-v14.50-debug.apk`** — *Archivo instalable*  
   Es el paquete compilado para dispositivos Android. Es el **único archivo necesario** para instalar la extensión HentaiLa en Aniyomi.
2. **`Source code (zip)`** — *Código fuente (ZIP)*  
   Copia del código fuente del repositorio comprimida en formato `.zip`. Está pensada para desarrolladores o usuarios que deseen revisar el código; **no es necesaria para instalar la extensión**.
3. **`Source code (tar.gz)`** — *Código fuente (TAR.GZ)*  
   Copia equivalente del código fuente comprimida en formato `.tar.gz`. Tampoco es necesaria para instalar la extensión.

> **¿Quieres instalar la extensión?**  
> Descarga únicamente el archivo que termina en **`.apk`** (`aniyomi-es.hentaila-v14.50-debug.apk`).  
> Los archivos `Source code (zip)` y `Source code (tar.gz)` contienen el código fuente y no son instaladores para Android.

---

## Compilación automatizada con GitHub Actions

El proyecto utiliza **GitHub Actions** para compilar automáticamente la extensión en los servidores de GitHub, por lo que **no es necesario instalar Android Studio, Android SDK ni JDK** en tu computador para obtener el APK.

Los registros de cada compilación pueden consultarse en la pestaña **Actions**:  
https://github.com/IngeOikawa/extension/actions

### Flujo del proceso

1. Se actualiza el código del proyecto en el repositorio (o se inicia el workflow manualmente desde la pestaña **Actions**).
2. Se ejecuta el workflow [`.github/workflows/build-hentaila.yml`](.github/workflows/build-hentaila.yml).
3. GitHub Actions prepara automáticamente el entorno de compilación (JDK y Gradle/Android).
4. Gradle compila el módulo de HentaiLa (`./gradlew :src:es:hentaila:assembleDebug`).
5. El APK generado se publica como artefacto de Actions y se adjunta como Asset en **GitHub Releases**.
6. Los usuarios pueden descargarlo directamente desde Releases o Actions.

---

## Estructura del repositorio

```text
extension/
│
├── .github/
│   └── workflows/
│       └── build-hentaila.yml    # Workflow de compilación y publicación APK en Releases
│
├── assets/
│   ├── hentaila-logo.png         # Logotipo de la extensión HentaiLa
│   ├── aniyomi-logo.png          # Logotipo oficial de Aniyomi
│   └── banner.png                # Banner horizontal del proyecto
│
├── anime-extensions-master/      # Base del proyecto de extensiones y código fuente de HentaiLa
│   └── src/es/hentaila/...
│
├── README.md                     # Documentación principal del repositorio
├── .gitattributes
└── .gitignore
```

---

## Referencias utilizadas

- **Repositorio de extensiones Yuzono:**  
  https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json  
  Utilizado como referencia para localizar e identificar la extensión de HentaiLa y estudiar su estructura original.
- **HentaiLa Node:**  
  https://github.com/rivest-oss/hentaila-node.git  
  Utilizado como referencia técnica para estudiar la interacción con HentaiLa y la obtención de los géneros asociados a cada publicación.
- **Repositorio de esta modificación:**  
  https://github.com/IngeOikawa/extension  
  Repositorio donde se mantiene el código fuente modificado y desde el cual se compilan y publican los APK.

---

## Créditos, independencia y avisos

- Este es un **proyecto independiente y no oficial**. No representa una versión oficial de HentaiLa ni de Aniyomi, ni existe afiliación, patrocinio o autorización oficial con dichos proyectos.
- Los nombres, marcas y logotipos pertenecen a sus respectivos titulares y se utilizan únicamente con fines descriptivos e informativos.
- El funcionamiento de la extensión depende de la disponibilidad y estructura del sitio web de HentaiLa.
- Se reconocen los proyectos originales y referencias técnicas consultadas durante el desarrollo; las modificaciones realizadas en este repositorio tienen como único propósito ampliar las opciones de filtrado de la extensión.
- Se conserva la licencia original del código fuente ([`LICENSE`](anime-extensions-master/LICENSE), Apache License 2.0).
