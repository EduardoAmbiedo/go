# Atualizador de times

Atualiza os elencos e as divisões dos times do Brasfoot com dados reais da API
pública da ESPN (66 ligas) e, para as Séries C e D do Brasileirão e os estaduais,
com a tabela da primeira fase no ge.globo (a mesma fonte da biblioteca
campeonato-brasileiro-api, lida direto em Python, sem precisar de Node). Gera uma
pasta nova, `C:\Brasfoot22-23\teams_atualizado`; a pasta `teams` original nunca é
alterada.

## Estaduais

- **26 estaduais** (primeira divisão), no grupo "Brasil - Estaduais" da janela.
  Paulista, Carioca, Mineiro e Gaúcho vêm da ESPN, com elencos; os outros 22, do
  ge.globo, só com os nomes dos times.
- **Divisões de acesso** (ge.globo, só nomes) de 15 estados: SP (A2, A3 e Segunda
  Divisão), MG (Módulo 2 e Segunda Divisão), RJ (A2 e Série B), AC, CE, ES, GO,
  MA, MS, PA, PB, PI, PR, SC e TO. PE e RS ficaram sem: falta uma divisão no meio
  (a A1 do PE, a A2 do RS), e pular uma divisão empurraria os times dela para
  baixo. Muitos clubes das divisões de acesso não existem nos arquivos do
  Brasfoot; esses aparecem como "sem correspondente" no relatório.
- O jogo monta cada estadual com os times de maior nível do estado (as vagas de
  cada estado estão em `conf_estadual`). O atualizador sobe os participantes reais
  acima dos demais times do estado, **sem tirar ninguém da sua divisão nacional**:
  quando as duas coisas conflitam (ex.: um time da Série C que não joga a A1 do
  Paulista), a divisão nacional vence e o caso aparece no relatório.
- Se o estadual real tem mais times que o do jogo (Paulista 16 contra 14 vagas),
  ficam os de maior nível.
- O **Pernambucano** ficou de fora: na edição 2026/27 a primeira fase só tem os
  times menores (os grandes entram depois). O `ligas.json` explica como incluir.
- Os estaduais acontecem de janeiro a abril; até a edição nova começar, valem os
  participantes da última edição.

## Como rodar

Dê dois cliques em **`Atualizar times.bat`**. Abre uma janela onde você:

- marca e desmarca **países, ligas e times** (clique na caixa ☑/☐; ◪ quer dizer
  "parcialmente marcado");
- procura por nome no campo **Buscar**;
- usa **Buscar lista de times** para ver os times de todas as ligas (só os nomes,
  leva segundos);
- clica em **Atualizar selecionados**: baixa só as ligas marcadas e gera a pasta.

A escolha fica guardada em `selecao.json` para a próxima vez.

Um time desmarcado de uma liga marcada **mantém o elenco atual**, mas continua
contando para as divisões (senão ele seria tratado como "de fora" e rebaixado).
Ligas desmarcadas não são tocadas.

Para atualizar tudo sem a janela:

```
powershell -ExecutionPolicy Bypass -File C:\Brasfoot22-23\_mod\atualizador\atualizar.ps1
```

Tudo leva uns 5 minutos (2 de download, 3 de processamento) e não precisa de
Chrome nem de bibliotecas extras: só o Python e o Java que já estão no PC.

## Como usar os times atualizados

O jogo lê sempre a pasta `teams`, e só ao começar um **jogo novo** (saves em
andamento têm a própria cópia dos times). Com o Brasfoot fechado, use os botões
da janela:

- **Usar no jogo:** guarda os times originais em `teams_original` (só na primeira
  vez) e põe os atualizados no lugar de `teams`. Depois comece um jogo novo.
- **Voltar ao original:** devolve os times originais para `teams`.

Os botões só apagam pastas geradas pelo atualizador (as que têm o arquivo
`.gerado_pelo_atualizador`). A atualização sempre parte dos times originais:
se `teams` já é uma pasta gerada, a base é `teams_original`.

## Clubes novos, força dos jogadores e dados dos clubes

- **Clubes que não existiam no Brasfoot** (ex.: Kilmarnock, divisões de acesso) são
  criados a partir de um time do mesmo país (no Brasil, do mesmo estado) de nível
  parecido, com nome, estádio, cores, elenco e escudo da ESPN (60x60 e 18x18) e
  uma camisa simples nas cores do clube. Times que vêm só do ge.globo (sem
  elenco) ganham 22 jogadores com nomes no estilo do país e o escudo padrão do
  jogo. Um clube com nome quase igual a um existente não é criado (pode ser o
  mesmo com outro nome): aparece no relatório para você casar à mão.
- **Força dos jogadores novos:** pelas partidas da temporada na ESPN (começou
  jogando vale mais que entrar do banco): os que mais jogam entram primeiro no
  elenco, recebem qualidade maior (3 a 9) e viram titulares. Quem já existia no
  arquivo mantém a qualidade e as características do Brasfoot.
- **Dados dos clubes:** nome do estádio e cores do uniforme reais (ESPN). A
  capacidade e o técnico não são trocados: a ESPN não traz a capacidade e o
  técnico que ela informa costuma estar desatualizado.

## O que é atualizado

- **Elenco:** até 25 jogadores por time (3 goleiros, 8 defensores, 8 meias, 6
  atacantes), com nome, idade e nacionalidade reais.
- **Jogadores que já existiam no arquivo** mantêm posição, lado, características,
  qualidade, estrela e titularidade.
- **Jogadores novos** recebem valores típicos da posição (a ESPN não tem nota).
- **Divisões:** o nível dos times é ajustado só o necessário para que, num jogo
  novo, cada time caia na divisão em que está na vida real.

## Arquivos

| Arquivo | O que é |
|---|---|
| `Atualizar times.bat` | Abre a janela de escolha (`escolher.py`) |
| `atualizar.ps1` | Roda tudo, sem janela |
| `selecao.json` | Última escolha de ligas e times feita na janela |
| `ligas.json` | Ligas coletadas, com país do Brasfoot e divisão (editável) |
| `nacionalidades.tsv` | Nacionalidade da ESPN → país do Brasfoot (editável) |
| `correspondencias.tsv` | Correções manuais de times (editável) |
| `relatorio.txt` | O que foi feito na última execução |
| `coletar.py` | Coleta (Python) |
| `java\` | Gravador dos arquivos `.ban` (Java) |

## Relatório e correções

O `relatorio.txt` lista, por liga, qual arquivo do Brasfoot cada time da ESPN
atualizou, os níveis ajustados, uma simulação de como ficam as divisões num jogo
novo e os casamentos que valem conferir (marcados com `?`).

Se um time casou errado ou não casou, acrescente uma linha em
`correspondencias.tsv`: `<liga:id>` TAB `<arquivo.ban>`, ou `-` para ignorar o
time. Os ids aparecem no relatório.

## Limitações conhecidas

- Clubes de países sem nenhum time no Brasfoot não são criados (não há modelo).
- Num jogo novo, países cujas ligas não forem marcadas têm só os 15 melhores
  times (regra do jogo): clubes pequenos desses países não aparecem.
- Algumas divisões do jogo têm menos vagas que a liga real (ex.: Bélgica 16
  contra 18); os excedentes caem uma divisão.
- Brasil: elencos só das Séries A e B (ESPN). As Séries C e D (ge.globo) vêm só
  com os nomes dos times: ajustam as divisões, mas os elencos ficam como estão.
  A Série D real tem 96 times e o jogo, 68 vagas: ficam na Série D os 64 que
  passaram da primeira fase, e as 4 vagas restantes vão para os melhores entre
  os eliminados.
- No Brasil, um nome com a sigla do estado ("Atlético-BA") só casa com times
  desse estado.
- Nove ligas da ESPN vêm sem elencos (Israel, Tailândia, Indonésia, Malásia,
  Singapura, Nigéria, Gana, Quênia, Uganda): só as divisões são ajustadas.
- `libertad_par.ban` já estava zerado na pasta original e continua assim.
