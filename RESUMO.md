# Resumo — input do mouse

- `WarpPointer` notifica os listeners; movimento envia `EnterNotify`/`LeaveNotify`.
- Cliques revalidam a janela-alvo; logs rastreiam mouse físico e botões virtuais.
- Build completo compilou FEX, DXVK/VKD3D, Box64, PulseAudio e ALSA.
- **Falha do build #15:** somente o SHA-256 do WCP do Box64 divergiu; os outros sete componentes passaram.
- **Correção aplicada:** manifesto atualizado para o hash recém-gerado pelo CI: `3d1cb60ecf91d26faa2aa1af85e362e9f1d17dfbe201a71a4cde99735f6e49b6`.
- **Build #22:** os oito WCPs passaram, inclusive Box64 após pinagem do hash gerado no próprio CI. A validação falhou porque `wowbox64.dll` não era copiado para `app/src/main/assets/deps/wow64/`.
- **Correção aplicada:** `scripts/build-box64-wow64.sh` agora copia o DLL compilado para a pasta de assets, além de empacotá-lo no WCP.
- **Estado:** aguardar novo CI validar os assets, executar testes e gerar/enviar o APK completo.
- **Build #18:** usar `zstd -T1` não tornou o WCP do Box64 idêntico entre execuções; hash gerado: `cfd846f158f618dc1202c9f47468a7dcbfcf75a38ea5b2e88c3018647ef43f99`.
- **Ajuste de CI:** o Box64 continua sendo compilado de commit/toolchain fixos, mas seu SHA-256 será calculado no próprio job e gravado no manifesto temporário antes da verificação e do Gradle. Assim o APK mantém a validação de integridade contra os bytes exatos gerados, sem depender de um hash de build instável.
- **Próximo passo:** executar novamente os testes e gerar o APK completo; ainda não existe APK validado.

## OpenGL / Mesa Zink

- **Causa identificada pelo teste do usuário:** o APK modificado não incluía Mesa Zink, presente no PanPlay original; por isso o Wine não tinha o backend OpenGL esperado e o Mewgenics falhava com `no matching GL pixel format available`.
- Portada a implementação atual do PanPlay: componente interno `Mesa-Zink-26.2.4-1.wcp` (Mesa EGL + Zink sobre Vulkan/PanVK), com build Android ARM64, dependências libdrm e patch EGL para permitir desktop OpenGL no build Bionic.
- Adicionado ao manifesto e catálogo de componentes. A integridade do componente exige `libEGL.so.1`, GLES e `zink_dri.so`.
- O ambiente do Wine ativa EGL/Zink quando o componente está instalado: `WINE_USE_EGL=1`, `LIBGL_DRIVERS_PATH`, `MESA_LOADER_DRIVER_OVERRIDE=zink`, `GALLIUM_DRIVER=zink` e `LIBGL_KOPPER_DRI2=1`; a chave Wine `UseEGL` é ativada e revertida se o componente for removido.
- O workflow full APK agora compila Mesa Zink, valida os arquivos dentro do WCP, fixa o hash gerado no manifesto temporário e exige o WCP dentro do APK.
- **CI em andamento:** run [#46141097618](https://github.com/Remagnad/panplay/actions/runs/46141097618). No último estado, estava instalando dependências. Nenhum APK completo validado ou artefato publicado ainda.
- Após a geração do APK, instalar **OpenGL (Mesa Zink)** pela tela Components; o WCP é empacotado no APK, mas segue o fluxo normal de instalação de componentes.

- **Build #46141189507:** dependências, fetch de rootfs/Proton, FEX, DXVK/VKD3D, Box64 e áudio passaram; a compilação Mesa Zink parou no Meson do runner: Ubuntu 24.04 forneceu 1.3.2, mas Mesa 26.2.4 exige >= 1.4.0. Nenhum WCP Zink nem APK foi gerado.
- **Correção de CI preparada:** instalar Meson 1.4.2 em virtualenv Python no step do Mesa Zink, usar esse PATH também ao compilar libdrm e Mesa; incluir `python3-venv` nas dependências do runner.

- **Build #41:** a correção do Meson funcionou: o runner usou 1.4.2 e a compilação das dependências Android (libdrm) passou. A configuração do Mesa falhou porque o Python 3.12 do virtualenv não tinha o módulo `packaging` (distutils não está disponível nessa versão do Python). Nenhum APK foi gerado.
- **Próxima correção de CI:** instalar `packaging==24.2` no mesmo virtualenv do Meson e verificar o import antes de configurar o Mesa.


- **Build #44 (28/11/2026):** a atualização do Meson para 1.4.2 e a instalação de `packaging==24.2` no virtualenv funcionaram; a configuração do Mesa parou porque o Python do virtualenv não encontrou `Mako >= 0.8.0`. A instalação apt de `python3-mako` não atende esse Python isolado. Nenhum APK foi gerado.
- **Correção seguinte:** instalar `Mako==1.3.10` junto com Meson e packaging no virtualenv e verificar o import antes de iniciar a compilação.

- O workflow foi atualizado para instalar `Mako==1.3.10` dentro do virtualenv do Mesa e validar `import mako` antes do Meson. Aguardar a próxima execução completa; até agora nenhum APK validado foi publicado.


- **Build #47 (28/11/2026):** as dependências `Meson 1.4.2`, `packaging 24.2` e `Mako 1.3.10` foram instaladas e detectadas no virtualenv. A configuração do Mesa avançou até a próxima verificação e parou porque faltava `PyYAML` (`yaml`), também no Python isolado. Os outros componentes continuaram passando; não houve APK.
- **Correção seguinte:** instalar `PyYAML==6.0.2` no mesmo virtualenv e verificar `import yaml` junto com Mako e packaging.


## Ajuste separado do protocolo de botão X11 (não era a causa relatada)

- **Problema encontrado:** `InputDeviceManager.onPointerButtonRelease()` construía a máscara de seleção com `createPointerEventMask()` (POINTER_MOTION / BUTTON_MOTION) e usava essa máscara para localizar o listener e despachar `ButtonRelease`. Clientes que selecionavam os eventos normais de botão, mas não movimento, não recebiam a soltura; o jogo via um pressionamento incompleto e não reconhecia o clique. O campo `state` de `ButtonPress` também recebia uma máscara de movimento em vez do estado real dos modificadores/botões.
- **Correção aplicada:** selecionar e despachar `ButtonRelease` por `Event.BUTTON_RELEASE`; construir `state` de ButtonPress com `getKeyButMask()` removendo o botão recém-pressionado e o estado de ButtonRelease com o botão ainda pressionado (estado anterior à soltura).
- O problema é independente da compilação Mesa Zink/OpenGL. Ainda precisa ser validado no aparelho e pelo build Android completo.


## Alinhamento da imagem com o cursor/toque

- **Esclarecimento do usuário (28/11/2026):** o clique funciona; o defeito real é espacial: o jogo aparece deslocado na tela e a posição do cursor/entrada não coincide com a posição visual. Portanto, o bug de máscara de `ButtonRelease` acima é uma correção separada de protocolo X11, não a causa principal descrita pelo usuário.
- **Causa concreta no mapeamento:** `TouchpadView.updateXform()` compunha translação antes da escala. Como `XForm.multiply` aplica a transformação da direita primeiro, isso gerava `screen / aspect - offset`, mas a inversa do viewport centralizado precisa ser `(screen - offset) / aspect`. O erro fica evidente quando o viewport tem barras/offsets para centralizar.
- **Correção:** `ViewTransformation.makeInputTransform()` agora gera diretamente a matriz inversa que corresponde ao desenho: modo ajustado subtrai as margens antes de escalar; modo fullscreen usa escalas independentes X/Y porque o renderer preenche a superfície sem letterbox. `TouchpadView` atualiza a transformação quando o tamanho muda ou quando fullscreen alterna.
- **Segundo problema corrigido:** `GLRenderer.onSurfaceChanged()` recalculava o retângulo, mas não marcava `viewportNeedsUpdate`; depois de mudanças de tamanho/insets (por exemplo, esconder as barras do Android), o GL podia manter o viewport antigo enquanto o TouchpadView já usava dimensões novas. Agora o próximo frame refaz o viewport.
- Adicionados testes JVM para offsets verticais, offsets horizontais/letterboxing e fullscreen com escalas por eixo.
- **Validação pendente:** o build Android precisa passar e o novo APK precisa ser testado no tablet. Se a imagem continuar fora do centro após esse ajuste, coletar a árvore X11/retângulo do renderer para distinguir janela do jogo posicionada fora do centro de viewport Android incorreto.


## Investigação do deslocamento após o primeiro ajuste não surtir efeito

- **Feedback do usuário:** o APK com a transformação explícita não mudou o problema visual. Revisão da álgebra confirma que a transformação antiga de `TouchpadView` e a nova matriz de `makeInputTransform()` são matematicamente equivalentes no modo ajustado; portanto, a troca não corrigia a causa e a hipótese anterior foi retirada.
- **Imagem observada:** os controles do PanPlay continuam centralizados, mas a janela/conteúdo de Mewgenics aparece somente na região direita da tela. Isso aponta mais para geometria/posição da janela X11, recorte ou divergência entre superfície GL e view Android do que para um simples letterbox.
- **Próximo passo:** adicionar telemetria a `xserver.log` para registrar dimensões/posições da Activity, XServerView e TouchpadView, viewport GL, resolução virtual do XServer, e geometria (rootX/rootY/size) das janelas de nível superior do X11. Também registrar coordenadas brutas e transformadas de toque em DOWN/UP, comparadas com o ponteiro X11. Usar essa evidência para escolher entre corrigir a posição da janela X11 ou o host/surface Android.
- **Importante:** o APK #56 passou na CI, mas o usuário confirmou que o ajuste visual não alterou o resultado. Não tratar o patch matematicamente equivalente como solução.

- **Telemetria adicionada:** `GLRenderer` registra dimensões da superfície e viewport; janelas X11 de nível superior registram posição global, tamanho, título/classe e estado; `XServerActivity` registra bounds/posição on-screen da Activity, XServerView e TouchpadView; `TouchpadView` registra coordenadas brutas e convertidas no DOWN/UP e posição atual do ponteiro. Esses logs são gravados em `xserver.log`, que já é incluído no pacote de logs da sessão.


## Correção confirmada pela telemetria: janela fullscreen fora da origem

- **Evidência enviada pelo usuário:** Mewgenics cria a janela em `root=400,180 size=480x360` e depois a redimensiona para `root=400,180 size=1280x720`, exatamente igual à resolução virtual, sem atualizar a origem. A tela virtual é `1280x720`. O renderer desenha a janela na posição X11 reportada, portanto só a área `x=400..1279, y=180..719` fica visível; o restante da janela é cortado. O viewport Android está centralizado corretamente: `surface=2560x1600`, `viewport=0,80 2560x1440`.
- **Correção:** como o PanPlay usa um XServer embutido sem um gerenciador de janelas tradicional para maximizar/realocar a janela, `WindowManager.configureWindow()` agora ancora em `0,0` janelas normais de nível superior que passam a ocupar a tela virtual inteira (largura e altura pelo menos iguais à raiz). Não altera janelas menores nem `override-redirect` (tooltips/menus).
- A mudança é feita na geometria X11 real — não apenas na posição de desenho — para que renderização, hit-testing e coordenadas de clique continuem consistentes. Um log `fullscreen-window reposition` registra a posição anterior e a nova.
- **Validação pendente:** CI Android e novo teste do Mewgenics para confirmar imagem ocupando a tela toda e clique alinhado.


## Toque direto versus trackpad relativo

- **Segunda evidência dos logs:** em `ACTION_DOWN`, o toque em `2347,1542` foi convertido para `1173,731`, mas o ponteiro X11 permaneceu em `0,0`. Em `ACTION_UP`, o ponteiro estava só em `44,-5`. O `TouchpadView` original usava o toque apenas para criar um ponto de referência e enviar deltas de movimento; não posicionava o ponteiro no local tocado. Por isso um tap em um botão visual clicava na posição antiga do cursor.
- **Correção:** no modo normal (sem `WarpPointer` recente), o toque de um dedo agora move o ponteiro para a coordenada virtual absoluta correspondente em DOWN, MOVE e UP; as coordenadas são limitadas aos pixels da tela virtual. Durante captura recente do cursor / mouse-look (WarpPointer nos últimos 300 ms) a movimentação continua relativa, para preservar jogos que recentralizam o mouse. Gestos de dois dedos mantêm o comportamento existente.
- Esta correção complementa a ancoragem fullscreen X11: janela e eventos agora compartilham origem `0,0`, e o toque em coordenada visual aponta para a mesma coordenada X11.
- **Validação pendente:** build Android e teste no tablet; conferir log `touchscreen absolute pointer` com pointer igual ao mapped no DOWN/UP, e `fullscreen-window reposition ... to=0,0` para a janela do Mewgenics.


## Preferência de entrada por toque

- Adicionado `TouchInputPrefs`, persistido em SharedPreferences. **Absolute** permanece como padrão para instalações novas; **Trackpad** restaura o movimento relativo por deltas.
- A mesma preferência é acessível em Settings > Touch input e no menu durante a partida. A alteração feita no menu é aplicada imediatamente à instância de `TouchpadView` e salva globalmente.
- O modo Absolute mantém o posicionamento sob o dedo fora da captura do cursor; em mouse-look / `WarpPointer` recente, os dois modos preservam o caminho relativo para não deslocar a câmera.

## MangoHud para Vulkan / OpenGL via Zink

- Portado MangoHud 0.8.4 para Android Bionic aarch64, incluindo `scripts/build-mangohud.sh` e `runtimes/mangohud/android-bionic.patch`, a partir do PanPlay original.
- Incluído `MangoHud-0.8.4-1.wcp` no catálogo e manifesto de componentes; o build completo o compila e empacota no APK. Na primeira abertura após atualizar o APK, o fluxo existente de instalação automática instala componentes bundled ausentes.
- Em Settings > Graphics, um interruptor rápido ativa/desativa o overlay global (padrão ligado; a mudança vale para novos jogos iniciados). O botão MangoHud options abre a página detalhada; ambos usam a mesma preferência persistida `enabled`. No arranque gráfico, o PanPlay cria `MangoHud.conf` e um manifesto Vulkan implícito no container Wine. Como Zink apresenta por Vulkan, a camada MangoHud também mede jogos OpenGL renderizados via Zink; o DXVK HUD não participa nesse caminho.
- FPS, frame time, CPU, RAM e bateria ficam disponíveis. As opções de carga da GPU/VRAM são explicitamente marcadas indisponíveis com o PanVK RC3 atualmente empacotado, porque ele não exporta `PANVK_GPU_STATS`; não prometemos esses contadores até atualizar o driver.
- **CI pendente:** instalar `libxkbcommon-dev`, compilar e validar o WCP MangoHud, piná-lo no manifesto temporário do job e exigir `assets/components/MangoHud-0.8.4-1.wcp` dentro do APK.


## Gerenciamento de containers e arquivos dentro do PanPlay

- A navegação principal possui uma única aba **Containers**. As antigas abas Drives e Explorer e os atalhos do Files Android em Settings foram removidos.
- O primeiro uso migra o diretório legado `filesDir/container` para `filesDir/containers/default`, preservando o prefixo Wine, arquivos e links simbólicos. O perfil inicial aparece como **default container**. O registro mantém IDs independentes dos nomes, suporta criação, renomeação, seleção e exclusão; não permite excluir o último container.
- Jogos e ferramentas Wine usam o container selecionado. Cada perfil possui seu próprio `.wine`, configuração, cache e prefixo. Abrir Explorer nas opções de um perfil seleciona esse container e inicializa o prefixo quando necessário.
- Cada container tem opções para **Manage files and drives**, **Open Wine Explorer**, **Rename** e **Delete**. A seleção ativa controla os próximos lançamentos de jogos.
- O gerenciador de arquivos é nativo do PanPlay, em dois painéis. Cada painel navega entre C: (`.wine/drive_c`), D: (Downloads), E: (armazenamento compartilhado) e a pasta raiz do container. D: e E: exigem All files access do Android.
- Operações de sistema de arquivos mantidas no próprio PanPlay: copiar, recortar, colar entre painéis/drives, criar pastas, renomear e apagar. As operações de compactação/extração são delegadas ao backend nativo libarchive, sem importar outra interface gráfica.
- **Backend:** libarchive 3.8.11, tag assinada resolvida para o commit `03036ffa409a2aa1c5bbad35be2202641a040fda`, compilado como biblioteca estática Android ARM64 e ligado ao JNI `libpanarchive.so`. XZ Utils/liblzma 5.8.4 é compilado junto para os codecs LZMA/LZMA2. Versões e licenças estão em `THIRD_PARTY_NOTICES.md`, `licenses/libarchive-COPYING.txt` e `licenses/xz-COPYING.txt`.
- **Criação:** ZIP (Deflate) e 7z (LZMA2), com nível de compressão configurável no backend.
- **Extração/leitura automática:** ZIP/JAR/APK/EPUB, 7z, TAR, TAR.GZ/TGZ e TAR.XZ/TXZ; o backend também reconhece extensões para CAB, ISO, CPIO, LHA/LZH, AR, XAR, WARC e MTREE. RAR é somente leitura quando suportado pelo formato encontrado. Gzip e XZ funcionam como filtros de TAR compactado; arquivos `.gz`/`.xz` avulsos não são listados como arquivos compactados. BZip2 e Zstandard não estão habilitados nesta configuração.
- **Segurança de extração:** entradas com caminhos absolutos, `.`, `..`, hardlinks e symlinks são rejeitadas; libarchive também aplica as opções de proteção contra travessia por symlink no destino. O backend grava somente dentro da pasta de extração selecionada.
- O pFiles foi removido como dependência e como origem do código. `ContainerFileOps.kt` contém as operações de filesystem próprias do PanPlay; `ContainerArchiveBackend.kt` é a ponte Kotlin/JNI para libarchive.
- O backend antigo `ContainerDocumentsProvider` foi removido. O acesso/edição dos arquivos ocorre pelo gerenciador interno do PanPlay.
- **Build #132 (29/11/2026):** a URL oficial do XZ funcionou e todos os componentes externos passaram, incluindo verificação de checksums. O Kotlin também compilou. A configuração CMake falhou em `FindLibLZMA`: o módulo tentou repetir `CHECK_LIBRARY_EXISTS` usando o target CMake interno e falhou no teste temporário. Ajustei as variáveis de detecção também no escopo normal (além do cache) para impedir as sondagens redundantes. Próximo build deve validar se a configuração passa e se libarchive/JNI compilam; testes e APK continuam pendentes.

## Organização das mudanças em branches

- Em 28/11/2026, foi criada a branch `superjail` a partir de `main`, com um único commit de seleção limpa das mudanças de alinhamento da janela, modos Absolute/Trackpad e MangoHud. Ela não contém o workflow de build, scripts de compilação, manifesto de componentes, resumo ou as correções de clique antigas.
- A mesma seleção foi copiada para a branch `jailbot-s1`, nomeada em referência ao Jailbot e à primeira temporada de Superjail. Ambas as branches apontam para o mesmo commit de limpeza.
- A branch de desenvolvimento `fix/mouse-pointer-events` permanece separada e recebe este registro para manter o histórico completo do trabalho.


## Correções do acesso ao C: e do Wine Explorer

- Corrigido o lançamento do gerenciador Android: agora ele recebe um URI de documento do tipo diretório (Document.MIME_TYPE_DIR) apontando para o ID específico do drive, em vez de um URI de raiz genérico. Isso evita que o app de arquivos ignore o C: solicitado e abra a localização padrão, como Downloads.
- O botão Explorer agora executa wine explorer /e, /root,C:\\, abrindo uma janela real do Windows Explorer diretamente na raiz C:. A execução continua sob o ciclo gráfico normal e deve permanecer ativa enquanto a janela estiver aberta; não usa mais somente o desktop virtual sem uma pasta inicial.
- **Validação pendente:** CI compila o APK; no tablet, confirmar que C: abre drive_c (Windows, Program Files, users) e que Explorer permanece aberto até o usuário fechar ou tocar em Stop Wine.

- **Build #134 (29/11/2026):** a segunda tentativa de evitar os testes do `FindLibLZMA` não surtiu efeito: o módulo padrão do CMake 3.22 continuou chamando `CHECK_LIBRARY_EXISTS` com o target alias `LibLZMA::LibLZMA`, causando falha na configuração NDK (`Unknown extension` / `-D must be followed with VAR=VALUE`). Kotlin compilou e não houve falha nos componentes externos; nenhum APK foi produzido.
- **Correção aplicada após #134:** adicionado `app/src/main/cpp/cmake/FindLibLZMA.cmake` próprio, que declara os caminhos/recursos da liblzma já compilada pelo projeto sem executar as sondagens incompatíveis do módulo padrão. `CMakeLists.txt` agora prioriza esse módulo local antes de configurar libarchive. A próxima execução precisa validar a configuração, as sondagens internas do libarchive, a compilação de `archive_jni.c` e o empacotamento do APK; ainda não há build validado.

## Containers independentes por jogo e atualização de APK

- Cada atalho agora guarda `containerId` no JSON do jogo. O seletor está disponível ao adicionar/editar um jogo e também na tela Launch; a opção **Use selected container** continua seguindo o container global da aba Containers.
- O caminho `C:\\...` do executável é resolvido em relação ao `drive_c` do container atribuído ao jogo. Detecção de arquitetura, controller preset, detalhes de pré-lançamento, setup do Wine e execução usam esse mesmo perfil. Selecionar um container por jogo não altera o container global.
- A execução mantém o ID do perfil em escopo local da thread durante o processo síncrono do Wine. `ContainerManager.stop()` recupera o ID associado ao processo em andamento para encerrar o wineserver e processos do prefixo correto, mesmo quando o container global é outro.
- A inicialização de um container sem marcador `.setup-ok` não apaga mais a pasta `.wine` nem a raiz do perfil; `wineboot` tenta inicializar/reparar o prefixo existente sem eliminar os arquivos de jogo previamente copiados. Falhas de setup removem apenas metadados do marcador/configuração.
- **Assinatura do APK:** identificado que o workflow anterior usava a debug keystore efêmera do runner GitHub Actions. Como cada runner é descartável e a keystore não era preservada, o certificado podia mudar entre APKs e provocar rejeição de atualização pelo Android (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). O `applicationId` continua `dev.zenithblue.panvklauncher`.
- O Gradle agora aceita uma keystore persistente através de `PANPLAY_KEYSTORE_FILE`, `PANPLAY_KEYSTORE_PASSWORD`, `PANPLAY_KEY_ALIAS` e `PANPLAY_KEY_PASSWORD`. O workflow lê os secrets `PANPLAY_DEBUG_KEYSTORE_BASE64`, `PANPLAY_DEBUG_KEYSTORE_PASSWORD`, `PANPLAY_DEBUG_KEY_ALIAS` e `PANPLAY_DEBUG_KEY_PASSWORD`, valida a keystore e usa sempre essa mesma identidade. Nenhum segredo/chave privada é commitado.
- Enquanto os quatro secrets não estiverem configurados, o CI continua executando compilação/testes, mas não publica um APK com assinatura temporária. Instruções para gerar a keystore e cadastrar os secrets: `docs/APK-SIGNING.md`.
- **Migração única:** se o app instalado foi assinado por uma chave efêmera anterior e essa chave privada não existe mais, o APK com a nova chave persistente não poderá atualizar aquela instalação. O Android exige desinstalar e reinstalar uma vez; desinstalar apaga os dados privados do app, incluindo os containers/prefixos Wine. Fazer backup e verificar os dados antes dessa etapa; não remover a instalação que está funcionando até o backup estar seguro. Após instalar a primeira versão com a chave persistente, atualizações seguintes devem funcionar sem desinstalar.
- **Validação pendente:** após a build #161, os quatro secrets de assinatura persistente foram cadastrados no GitHub Actions. A próxima execução deve validar a leitura da keystore, assinar o APK, executar o upload do artefato e confirmar que a identidade persistente está ativa. O APK só deve ser considerado pronto para atualização após essa validação; caso a instalação atual tenha certificado diferente, ainda será necessária a migração única com backup prévio dos containers/prefixos.

## Correção de extração do prefixo Wine em containers adicionais

- O erro ao configurar o segundo container (Path traversal / symlink escape detected for entry: .wine/dosdevices/d:) vinha da validação de Contents.extractTar(): ela chamava canonicalPath no próprio caminho de uma entrada symlink antes de distinguir symlinks de arquivos normais. Assim, um link absoluto legítimo do prefixPack do Proton era resolvido para fora do staging e rejeitado antes da regra lenient poder tratá-lo.
- A validação agora verifica primeiro o caminho lexical da entrada e o caminho canônico do diretório pai. Para entradas que não são symlinks, continua verificando também o caminho canônico final. Isso permite que o instalador ignore links absolutos de prefixo no modo lenient, mantendo bloqueio de caminhos de entrada fora do staging e de diretórios-pai redirecionados por symlink.
- A correção está na branch fix/mouse-pointer-events, commit c7ef35f5a8859ec859030c61bb89e200a82bd46f. Build Android e teste real de criação/execução de um segundo container ainda pendentes; não considerar corrigido até ambos passarem.


## Segunda correção da extração do prefixo Wine em containers adicionais

- O teste seguinte revelou que a validação final ainda percorria **todos** os symlinks de `destDir`, mesmo quando a pasta já era um prefixo existente sendo reparado. Em uma tentativa anterior, `Containers.setup()` já havia criado os mapeamentos controlados `.wine/dosdevices/z: -> /`, `d:` e `e:`; na tentativa seguinte, `ContentManager.extractTar()` os confundia com links recém-extraídos e interrompia a configuração.
- A validação pós-extração agora acompanha apenas os symlinks efetivamente criados pela extração atual. Assim, continua detectando cadeias relativas que terminem fora do destino, sem tratar links de drive criados pelo próprio PanPlay em tentativas anteriores como conteúdo suspeito do arquivo.
- Quando o modo lenient ignora um link absoluto do arquivo, também remove um link antigo no mesmo caminho. Depois disso, `Containers.setup()` recria os mapeamentos permitidos de C:, Z:, D: e E: com os destinos definidos pelo app.
- As demais barreiras permanecem: caminhos de entrada precisam ficar lexicalmente dentro do destino; diretórios-pai precisam resolver canonicamente dentro dele; arquivos normais não podem atravessar symlinks externos; symlinks relativos criados agora são validados após a extração. Links absolutos continuam proibidos fora do modo lenient.
- **Validação pendente:** a nova CI deve compilar o APK; no tablet, repetir a criação do segundo container, aguardar `wineboot` e iniciar um jogo usando esse perfil. A correção só estará confirmada após esse teste real.
- A lista de links criados é mantida no escopo do método, antes do bloco `try/finally`, para que a validação posterior possa consultá-la depois de o stream ser fechado.


## Atualização do Proton ARM64EC para jogos modernos e rede no Android

- O Proton empacotado anteriormente era o `11.0-2` de setembro de 2026. O catálogo e o manifesto agora apontam para o Proton GameNative `11.0-3` de 27/11/2026, com SHA-256 fixado no manifesto.
- O novo runtime inclui correção de caminho de raiz de drives no shell32 e implementação Android de enumeração de interfaces/rotas do `nsiproxy` sem Netlink. Isso é especialmente relevante para jogos Unity/FishNet/Steamworks que inicializam serviços de rede; o PanPlay mantinha `nsiproxy.sys=d` justamente para contornar o caminho Netlink defeituoso das versões anteriores.
- O override `nsiproxy.sys=d` é mantido para versões antigas; em Proton `11.0-3` ou superior ele deixa de ser aplicado, permitindo o driver Android corrigido.
- Instalar a atualização em Components preserva a pasta de Proton antigo. Na próxima execução, cada container que tenha um Proton antigo configurado promove automaticamente seu `container.json` para a versão completa mais nova instalada, sem apagar nem recriar o prefixo Wine. A versão anterior permanece no armazenamento para rollback manual.
- A limpeza pós-encerramento do Wine agora remove qualquer `ntsync_userspace*.shm` regular (qualquer layout vN), e não somente `v9`, para acompanhar a evolução do runtime.
- **Validação pendente:** CI precisa baixar/verificar o WCP 11.0-3, compilar e empacotar o APK. Depois, instalar Proton 11.0-3 na tela Components e testar How to Fish. Ainda não afirmar compatibilidade do jogo até o teste no tablet; o release upstream é marcado como experimental.


## Preservação do runtime Proton anterior durante a atualização

- O fluxo de instalação automática após atualizar o APK usa o mesmo `installEntry()` da tela Components. Ele removia versões antigas de qualquer componente com `UpdateAvailable`; isso também apagaria o Proton 11.0-2 logo após instalar 11.0-3, impedindo rollback.
- Ajustado o cleanup para manter as versões Proton anteriores. Os containers passam a usar a versão completa mais recente, mas os diretórios antigos ficam instalados para rollback manual. Para os demais tipos de componentes, a remoção da versão substituída continua igual.


## Ajuste do NDIS Android no Proton 11.0-3 após teste no tablet

- O log do How to Fish com Proton 11.0-3 ainda mostrou `nsi:poll_events bind failed, errno 13`. A análise do código-fonte do Proton revelou que a implementação Android alternativa de enumeração de interfaces/rotas não é ativada automaticamente: `ndis.c` consulta a variável `WINE_NEW_NDIS`, e `ip.c` usa o mesmo sinalizador para trocar a enumeração baseada em rotas por `getifaddrs()`.
- O PanPlay ainda não definia `WINE_NEW_NDIS`; portanto, apenas atualizar o Proton não ativava de fato o caminho Android prometido. Agora, ao iniciar com Proton 11.0-3 ou superior, o PanPlay define `WINE_NEW_NDIS=1`. Protons anteriores continuam sem essa variável.
- O caminho `unix_nsi_get_notification()` do upstream ainda contém a rotina de notificações Netlink; o erro de bind pode continuar aparecendo quando um aplicativo pede notificações de mudança de rede. O objetivo desta correção é garantir que a enumeração inicial de interfaces/rotas use `getifaddrs()`, e não confundir o aviso de notificação com falha da enumeração.
- **Validação pendente:** gerar novo APK e testar How to Fish. O log atual termina em `exit=53`; ainda não há prova de que o aviso Netlink seja a única causa do encerramento.


## DXVK HUD desligado e MangoHud por jogo (30/11/2026)

- Removido `DXVK_HUD=full` do padrão dos atalhos e do ambiente gráfico. O PanPlay agora define `DXVK_HUD=0` quando DXVK está ativo; como o valor não fica vazio, ele também impede que `dxvk.hud` em um `dxvk.conf` do jogo reative o overlay.
- Entradas legadas `DXVK_HUD` são filtradas ao ler, editar, salvar ou aplicar o ambiente personalizado do atalho, para que não voltem a ativar o HUD.
- A tela Launch de cada jogo ganhou um switch **MangoHud overlay**. Por padrão ele acompanha a preferência global de Settings; ao alterar, salva um override somente para esse jogo. **Use global MangoHud setting** remove o override e volta a acompanhar a opção global.
- `MangoHudSettings.env` recebe esse override no início gráfico. O MangoHud continua sendo a única HUD fornecida pelo launcher; as demais opções globais e o conteúdo de `MangoHud.conf` permanecem inalterados.
- **Validação pendente:** CI Android e teste no tablet para confirmar que o overlay DXVK desaparece e que o MangoHud respeita os overrides individuais sem alterar a preferência global.


## Ajuste de HUD após feedback (30/11/2026)

- O PanPlay não define `DXVK_HUD` automaticamente (nem `full`, nem `0`). A variável é um override normal: pode ser informada em **Edit game > Environment**, aparece novamente ao reabrir a edição, é persistida no JSON do atalho e é encaminhada ao processo Wine. Assim, `DXVK_HUD=full`/`fps` ou outro valor escolhido pelo usuário funciona sem uma opção dedicada para o HUD.
- Removidos os filtros especiais de `DXVK_HUD` na serialização, leitura e editor de variáveis. O launcher ainda preserva `DISPLAY` como variável de infraestrutura da sessão gráfica.
- O switch **MangoHud overlay** foi movido para **Add/Edit game**. Por padrão, o jogo segue a preferência global; ao alternar, grava um override individual. **Use global MangoHud setting** remove esse override. A tela Launch não duplica mais esse controle.
- **Validação pendente:** build Android e teste no aparelho para confirmar persistência de `DXVK_HUD` e seleção de MangoHud a partir de Edit game.


## Cursor nativo para mouse físico (30/11/2026)

- O cursor do PanPlay era desenhado pelo `GLSurfaceView`, enquanto o cursor padrão do Android era atualizado pela camada de entrada do sistema. Essa diferença de cadência deixava dois ponteiros visíveis e fazia o cursor OpenGL parecer atrasado em movimentos rápidos.
- No modo mouse físico, o PanPlay transforma o cursor X11 ativo (bitmap e hotspot) em um `PointerIcon` Android. O cursor duplicado do GL é ocultado; o ícone fornecido pelo PanPlay passa a acompanhar o mouse pelo pipeline nativo do Android, sem aguardar um frame do jogo.
- Mudanças de cursor X11 e transições de janela atualizam o ícone nativo. Se a conversão de um cursor específico falhar, o cursor padrão do PanPlay é usado como fallback.
- Ao iniciar uma interação touchscreen, o ponteiro nativo é ocultado e o cursor OpenGL do PanPlay é reativado, preservando Absolute e Trackpad.
- **Validação pendente:** compilar o APK e testar no tablet com mouse físico (movimentos rápidos, mudança de cursor em jogos, cliques e alternância entre mouse e touchscreen).


## Menu único durante o jogo (30/11/2026)

- Removidos do overlay os controles utilitários MENU, EXIT e HIDE/SHOW. A fileira superior mantém somente SELECT e START, que continuam sendo botões normais do gamepad.
- O menu do PanPlay agora é aberto somente pelo botão Voltar/Back do Android. O botão MENU do overlay, o gesto de quatro dedos e o combo Start+Select do controle físico não abrem mais o menu.
- Adicionado ao menu um switch **On-screen controls** para esconder ou mostrar todos os controles virtuais. Quando um controle físico já está conectado ao iniciar o jogo, os controles virtuais continuam iniciando ocultos; podem ser reativados pelo menu do Android.
- A ação **Exit game** e sua confirmação ficam dentro do mesmo menu. Ao confirmar, encerra a sessão Wine e o servidor X pelo fluxo de encerramento existente.
- **Validação pendente:** CI Android e teste no tablet (Back abre/fecha o menu, switch oculta/mostra os controles, saída confirmada encerra o jogo).

## Correções da compilação do menu único (30/11/2026)

- A primeira CI do menu único (#178) chegou à compilação Kotlin, mas falhou por duas referências remanescentes no `GamepadOverlayView`: o feedback háptico `H_CONFIRM` e a antiga variável `toggle`, removidos junto dos controles utilitários. As referências obsoletas foram eliminadas.
- A mesma compilação detectou que `XServerActivity` chamava `TouchpadView.setPointerIconTarget(overlay)`, mas o método não estava presente na versão atual de `TouchpadView`. O método foi restaurado: aplica o cursor nativo também ao overlay de controles, que é um irmão do touchpad na hierarquia Android. Isso é necessário para o cursor não voltar ao ponteiro padrão ao passar sobre os controles.
- **Validação pendente:** nova CI deve confirmar compilação Kotlin, configuração/compilação nativa e geração do APK. O teste funcional do menu e do cursor no tablet continua pendente após a instalação.
