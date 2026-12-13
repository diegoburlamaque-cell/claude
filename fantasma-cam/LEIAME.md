# FantasmaCam 👻

App Android: você tira uma foto (ou escolhe uma da galeria) e o app mistura
uma aparição paranormal nela, de um jeito que pareça ter sido capturada pela câmera.

## Como fica realista

- **Analisa a foto no próprio celular** (ML Kit, sem internet): encontra as pessoas e os
  rostos. As aparições ficam **atrás** das pessoas, no mesmo chão e na mesma escala delas.
- **Usa a própria foto**: o duplo espiritual e o rosto atrás de você são feitos com o corpo
  e o rosto reais de quem está na foto; os olhos possuídos escurecem os olhos de verdade.
- **Mistura de luz e sombra** em vez de colar desenhos: vultos escurecem como sombra (a
  textura da foto continua aparecendo), espíritos clareiam como névoa luminosa, com bordas
  esfumaçadas, refração do ar e a cor da luz da cena.
- **Granulado igual ao da câmera**: o app mede o ruído do sensor e o repõe na aparição.
- **A foto continua a mesma**: resolução original e, com "Cores originais" ligado (padrão),
  nenhuma cor é alterada fora da aparição. Segure a foto para comparar com a original.

## Aparições (14)

Dama de branco · Vulto · Figura espiando · Criança fantasma · Duplo espiritual* ·
Rosto atrás de você** · Olhos possuídos** · Mão de sombra · Orbes · Ectoplasma ·
Luz espiritual · Presença invisível · Rosto na escuridão · Olhos no escuro

\* precisa de uma pessoa na foto · \*\* precisa de um rosto visível

Escolha uma na lista ou deixe em "Aparição aleatória". A barra **Intensidade** deixa a
aparição mais discreta (esquerda) ou mais forte (direita); no meio é o padrão.

## Botões

| Botão | O que faz |
|---|---|
| 📷 Tirar foto | Abre a câmera do celular |
| 🖼️ Galeria | Usa uma foto que já existe |
| 👻 Outro | Sorteia outra aparição (ou outra versão da escolhida) na mesma foto |
| 💾 Salvar | Salva em *Imagens/FantasmaCam* |
| 📤 Enviar | Compartilha (WhatsApp etc.) |

## Como instalar no celular

**Pelo GitHub (sem instalar nada no computador):**
1. Abra a Release **fantasma-cam-latest** do repositório no celular.
2. Baixe **FantasmaCam.apk** e abra. O Android vai pedir para permitir
   "instalar apps desconhecidos": permita para o app que você usou para abrir o arquivo.

**Pelo Android Studio:** abra a pasta `fantasma-cam`, conecte o celular com
depuração USB ligada e clique em ▶ Run.

**Pela linha de comando** (com o Android SDK instalado):
```
cd fantasma-cam
./gradlew assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

Requer Android 7.0 ou mais novo. Se já tiver a versão anterior, é só instalar por cima. O app usa o próprio app de câmera do celular,
então não pede permissão de câmera.
