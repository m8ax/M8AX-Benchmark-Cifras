# M8AX Benchmark Cifras

Mi juego de las cifras para Android 8 O Superior. En mi minero esta pantalla
va limitada para no robarle CPU al minado. Aquí no: aquí el móvil va solo a
esto y se ve lo que da de sí.

## Lo Que Hace

- Automático: cuentas sin parar con 2, 3, 4 o 5 cifras como máximo en los
  6 números y el objetivo hasta un dígito más. Con 4 cifras puede salir 1,
  456 o 9.999, es el máximo, no que salgan siempre 4. La elección se queda
  guardada. Cada vez que le das a Automático empieza de cero todo.
- Resolver Manual: tus 6 números de 1 a 99.999 y tu objetivo de 1 a
  999.999. Busca el mejor resultado y si repites la misma cuenta no
  empeora nunca, te dice que ya está resuelta.
- Aleatorio: eliges 2, 3, 4 o 5 cifras y te genera la cuenta.
- Pausa y Seguir. Hilos de 1 al máximo que detecte tu móvil, se aplica al
  momento y recuerda tu elección.
- Estadísticas: OBJ/S en ventana real de 5 segundos, total, exactas,
  fallos con su %, diferencia con el objetivo, nodos y tiempo en d h m s.
- Lo de la Luna como en mis simulaciones: las cuentas escritas seguidas,
  cada carácter 2,5 mm. Distancia, km/h, vuelta a la Luna (10.921 km),
  vuelta a la Tierra (40.075 km) y llegar a la Luna (384.400 km).
- Reloj analógico a la derecha, en el centro, con 5 agujas: velocidad
  de cuentas en OBJ/S en cian con flecha y arco, en escala logarítmica
  (10, 100, 1k, 10k y 100k, rotulados en cian en la esfera, con OBJ/S
  dentro); la hora en 24h en magenta con flecha, una vuelta al día; y
  hora, minutos y segundos, con el segundero suave. Va en su propio
  hueco, sin que lo pisen los números.

El motor es C++ nativo, sin librerías gordas, por eso la APK ocupa tan
poco. Recuerda los conjuntos ya explorados porque el mismo conjunto se
alcanza por muchos caminos y repetirlo no aporta nada. Medido: entre 1,9
y 3 veces más cuentas por segundo según las cifras, con los mismos
resultados. Probé asm y NEON y aquí no aportaban, así que no los metí.

## Compilar

JDK 17, Android SDK 34 y NDK 26. `build.sh` busca el toolchain en
`~/workspace/android-toolchain` o donde diga `ANDROID_TOOLCHAIN`.

La firma no va en el código. Para firmar con tu clave:

```bash
M8AX_KEYSTORE=/ruta/a/tu-clave.keystore M8AX_KS_PASS=tu-clave ./build.sh
```

Sin eso el script se para antes de firmar. La APK sale en
`build/M8AX-Cifras.apk`.

## M8AX

- YouTube: https://youtube.com/@m8ax
- GitHub: https://github.com/m8ax
- Donar Con PayPal: https://paypal.me/m8ax

## Firma

M8AX MvIiIaX The Algorithm Man

La APK va firmada con un certificado a ese nombre, válido durante
100 años (36.525 días). La clave privada no va en el código fuente:
guárdala aparte y no la compartas, porque quien la tenga puede firmar
como M8AX MvIiIaX The Algorithm Man y Android aceptará sus APK como
actualizaciones de esta.