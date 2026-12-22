# Como usar o DebugGuard 1.5.4

Aparelho: Galaxy S25. Pacote: `dev.satin.debugguard`.

## Como você abre a CAIXA

A CAIXA está **oculta** (sem ícone). Abertura habitual: **Settings → Apps → CAIXA → Open**. A rotina Samsung “App opened” ainda dispara o Perfil seguro. Ao sair, voltar ao **Settings** ou ao **launcher** deve encerrar a sessão pausada.

## O que a rotina faz agora

Ao abrir um app protegido (por padrão **Gov.br / CAIXA / FGTS / Nu**):

1. Pausa de verdade: `development_settings_enabled`, `adb_enabled` e `adb_wifi_enabled` → `0`
2. Reabre o app bancário (a Action da Samsung cancela a biometria; o relançamento devolve a tela)
3. Só CAIXA: se o ADB estava ligado quando ela abriu, ela já checou e mostra o aviso de modo desenvolvedor antes da rotina rodar; ~4 s depois encerra o próprio processo. Se ela sai da frente até 15 s após a pausa, o Guard a reabre uma vez, já num processo novo e com ADB off. O aviso aparece por um instante, mas não é preciso abrir de novo
4. O banco saiu quando outro app (Settings, launcher, qualquer um) abriu depois dele **e** a tela do banco foi parada (home, recentes, app fechado). Overlay de outro app sobre o banco só conta depois de 60 s. Com o banco fora por ~10 s seguidos e pelo menos 60 s de pausa, o ADB volta. Ou toque em **Restaurar**

## Notificações (1.4.8)

Toggles no app (padrão: tudo off — painel limpo):

- **Mostrar no painel (perfil seguro)** — aviso contínuo no dia a dia
- **Notificação extra de pausa** — segunda notificação
- **Som / vibração** — canais com som
- Botão para **configurações de notificação do sistema**

Com os toggles off, o Guard remove a entrada do painel após o start obrigatório do Android. Durante a pausa ADB a notificação fica sempre: sem serviço em primeiro plano, o Freecess da Samsung congela o Guard ~1 min depois e o ADB não volta.

**1.4.5:** empate launcher/CAIXA (~6 ms) → restore no meio da sessão.

**1.4.6:** margem fixa de 5 s → sessão ok, mas restore podia ficar preso (>2 min) até Restaurar.

**1.4.7:** saída = foreign **fresco** (≤20 s) e na frente (≥1,5 s). Blip do trampoline envelhece e para de contar; voltar ao Settings conta. Rollback: `v1.4.4`.

**1.5.0:** CAIXA 6.2.1 trocou os nomes ofuscados das activities; sem `<queries>` o launch intent vinha nulo e o fallback fixo falhava. Agora o manifesto declara os bancos e o fallback da CAIXA saiu. Pausa com journal ativo mas ADB religado por fora tira um snapshot novo em vez de falhar. Notificação obrigatória durante a pausa (Freecess).

**1.5.1:** a regra de 20 s expirava antes dos 60 s de carência: quem fechava a CAIXA e ficava na home mantinha o ADB pausado por horas. Saída agora sem prazo de validade (regra do passo 4).

**1.5.2:** reabertura única quando a CAIXA se fecha sozinha logo após a pausa (passo 3). A saída passa a exigir a parada da tela do banco no lugar da margem de 1,5 s, e os eventos são lidos de forma incremental (6 h só na primeira leitura).

## Apps protegidos (1.5.3)

**Apps protegidos → Selecionar apps** define quais apps o Guard reconhece. Marque os mesmos na rotina Samsung.

## Animações (1.5.4)

As três escalas ficam em `0.5×`. Se algo mudar, o Guard repõe, inclusive durante a pausa.

## Instalação

```bash
adb install -r build/debugguard.apk
adb shell pm grant --user 0 dev.satin.debugguard android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant --user 0 dev.satin.debugguard android.permission.POST_NOTIFICATIONS
adb shell appops set --user 0 dev.satin.debugguard GET_USAGE_STATS allow
```

Abra o DebugGuard uma vez. Rotina Samsung **App opened** → ação **Perfil seguro** (mesmo atalho; o comportamento agora é pausar ADB).

## Botões no app

- **Aplicar perfil seguro** — só indicador `0`, ADB continua ligado (uso manual / dia a dia sem banco).
- **Pausar depurações** — mesma pausa da rotina, na mão.
- **Restaurar** — religa ADB com os valores salvos.

## Notas

- Enquanto o banco estiver aberto, o Wi‑Fi debugging cai — esperado.
- Restauração automática usa os eventos de uso do Android (`UsageEvents`); se falhar, use a notificação **Restaurar**.
- Shell de emergência: `adb shell am start -a dev.satin.debugguard.action.RESTORE -n dev.satin.debugguard/.ApplySafeProfileActivity` (quando o ADB já tiver voltado por outro meio).
