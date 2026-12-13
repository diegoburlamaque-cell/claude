# FantasmaCam 👻

App Android simples: você tira uma foto (ou escolhe uma da galeria) e o app
coloca uma assombração nela. A cada foto sai uma aparição diferente, sorteada entre:

- **Espírito**: uma "dama de branco" translúcida, de cabelo comprido e olhos vazios
- **Vulto**: uma pessoa de sombra no fundo, às vezes com olhos brilhando
- **Rosto**: um rosto pálido de olhos fundos e boca escancarada saindo da escuridão
- **Olhos**: pares de olhos brilhando no escuro

A foto também fica mais fria e escura, com vinheta e granulado de filme antigo.
Tudo é desenhado por código, sem imagens externas, então nenhuma foto sai igual.

## Botões

| Botão | O que faz |
|---|---|
| 📷 Tirar foto | Abre a câmera do celular |
| 🖼️ Galeria | Usa uma foto que já existe |
| 👻 Outro | Sorteia outra assombração na mesma foto |
| 💾 Salvar | Salva em *Imagens/FantasmaCam* |
| 📤 Enviar | Compartilha (WhatsApp etc.) |

## Como instalar no celular

**Pelo GitHub (sem instalar nada no computador):**
1. No repositório, abra a aba **Actions** → **FantasmaCam APK** → a execução mais recente.
2. Baixe o arquivo **FantasmaCam-apk** (é um .zip com o `app-debug.apk`).
3. Passe o `.apk` para o celular e abra. O Android vai pedir para permitir
   "instalar apps desconhecidos": permita para o app que você usou para abrir o arquivo.

**Pelo Android Studio:** abra a pasta `fantasma-cam`, conecte o celular com
depuração USB ligada e clique em ▶ Run.

**Pela linha de comando** (com o Android SDK instalado):
```
cd fantasma-cam
./gradlew assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

Requer Android 7.0 ou mais novo. O app usa o próprio app de câmera do celular,
então não pede permissão de câmera.
