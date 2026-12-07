"""Coleta elencos reais da ESPN para o atualizador de times do Brasfoot.

Lê as ligas de ligas.json, baixa os times e os elencos da API pública da ESPN e
grava tudo em dados_coletados.json, que o gravador em Java usa para gerar a
pasta de times nova. As Séries C e D do Brasileirão, que a ESPN não tem, vêm só
com os nomes dos times, da tabela da primeira fase no ge.globo (a mesma fonte da
biblioteca campeonato-brasileiro-api). Usa só a biblioteca padrão do Python.

Uso:  python coletar.py [--ligas bra.1,bra.2,ge.c] [--saida arquivo.json]
"""
import argparse
import json
import re
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path

PASTA = Path(__file__).resolve().parent
ESPN = "https://site.api.espn.com/apis/site/v2/sports/soccer"
ESPN_CORE = "https://sports.core.api.espn.com/v2/sports/soccer"

# Posição da ESPN -> Brasfoot (0 goleiro, 1 lateral, 2 zagueiro, 3 meio-campo, 4 atacante).
# "D" vem como zagueiro; o gravador separa os laterais.
POSICOES = {"G": 0, "D": 2, "M": 3, "F": 4}


def carregar_tabela(nome):
    tabela = {}
    for linha in (PASTA / nome).read_text(encoding="utf-8-sig").splitlines():
        if "\t" in linha and not linha.startswith("#"):
            a, b = linha.split("\t", 1)
            tabela[a.strip()] = b.strip()
    return tabela


def espn(caminho):
    for tentativa in range(4):
        try:
            with urllib.request.urlopen(f"{ESPN}/{caminho}", timeout=30) as r:
                return json.load(r)
        except Exception:
            if tentativa == 3:
                raise
            time.sleep(2 * (tentativa + 1))


def elenco(codigo, time_id, paises, nacionalidades, sem_pais):
    jogadores = []
    for a in espn(f"{codigo}/teams/{time_id}/roster").get("athletes", []):
        if a.get("age") is None:
            continue  # jogadores da base sem cadastro completo
        posicao = (a.get("position") or {}).get("abbreviation")
        nacionalidade = a.get("citizenship")
        nome_brasfoot = nacionalidades.get(nacionalidade)
        if nacionalidade and nome_brasfoot is None:
            sem_pais.add(nacionalidade)
        jersey = str(a.get("jersey", ""))
        estat = estatisticas(a)
        jogadores.append({
            "nome": a.get("displayName"),
            "nome_completo": a.get("fullName"),
            "idade": a.get("age"),
            "posicao": POSICOES.get(posicao),
            "camisa": int(jersey) if jersey.isdigit() else None,
            "nacionalidade": nacionalidade,
            "pais": paises.get(nome_brasfoot) if nome_brasfoot else None,
            # Temporada atual: jogos, vezes que entrou do banco, gols e assistências.
            "jogos": int(estat.get("appearances", 0)),
            "entradas": int(estat.get("subIns", 0)),
            "gols": int(estat.get("totalGoals", 0)),
            "assistencias": int(estat.get("goalAssists", 0)),
        })
    return jogadores


def estatisticas(atleta):
    valores = {}
    for categoria in ((atleta.get("statistics") or {}).get("splits") or {}).get("categories", []):
        for s in categoria.get("stats", []):
            if s.get("value") is not None:
                valores[s["name"]] = s["value"]
    return valores


def estadio(codigo, time_id):
    """Nome do estádio pela API "core" da ESPN (a capacidade não vem preenchida)."""
    try:
        with urllib.request.urlopen(f"{ESPN_CORE}/leagues/{codigo}/teams/{time_id}", timeout=30) as r:
            return (json.load(r).get("venue") or {}).get("fullName")
    except Exception:
        return None


def coletar_liga(liga, paises, nacionalidades, sem_pais):
    dados = espn(f"{liga['codigo']}/teams")
    ligas = dados.get("sports", [{}])[0].get("leagues", [])
    itens = ligas[0].get("teams", []) if ligas else []
    times = [i["team"] for i in itens]

    def um_time(t):
        return {
            "id": int(t["id"]),
            "nome": t.get("displayName"),
            "nome_curto": t.get("shortDisplayName"),
            "cor1": "#" + t["color"].upper() if t.get("color") else None,
            "cor2": "#" + t["alternateColor"].upper() if t.get("alternateColor") else None,
            "escudo": (t.get("logos") or [{}])[0].get("href"),
            "estadio": estadio(liga["codigo"], t["id"]),
            "jogadores": elenco(liga["codigo"], t["id"], paises, nacionalidades, sem_pais),
        }

    with ThreadPoolExecutor(6) as ex:
        return list(ex.map(um_time, times))


# ---------------------------------------------------------------- ge.globo

def baixar(url):
    pedido = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    for tentativa in range(4):
        try:
            with urllib.request.urlopen(pedido, timeout=30) as r:
                return r.read().decode("utf-8")
        except Exception:
            if tentativa == 3:
                raise
            time.sleep(2 * (tentativa + 1))


def literal_js(texto, nome):
    """Recorta o objeto de 'const <nome> = {...}' de um script da página."""
    marca = f"const {nome} = "
    i = texto.index(marca) + len(marca)
    nivel, j, aspas, escape = 0, i, None, False
    while True:
        c = texto[j]
        if aspas:
            if escape:
                escape = False
            elif c == "\\":
                escape = True
            elif c == aspas:
                aspas = None
        elif c in "\"'":
            aspas = c
        elif c in "{[":
            nivel += 1
        elif c in "}]":
            nivel -= 1
            if nivel == 0:
                return texto[i:j + 1]
        j += 1


def coletar_liga_ge(liga):
    """Times da primeira fase de um campeonato no ge.globo. A página mostra a
    fase atual (no fim do ano, só o mata-mata); a tabela da primeira fase, com
    todos os times, vem da API que o próprio site usa."""
    html = baixar(liga["url"])
    if "const classificacao = " not in html:
        return coletar_liga_ge_v2(liga, html)
    pagina = json.loads(literal_js(html, "classificacao"))
    tuuid = re.search(r"tUUID[\"']?\s*[:=]\s*[\"']([0-9a-f-]{36})", html).group(1)
    fases = pagina.get("fases_navegacao") or []
    fase = fases[0]["slug"] if fases else pagina["fase"]["slug"]
    tabela = json.loads(baixar(f"https://api.globoesporte.globo.com/tabela/{tuuid}/fase/{fase}/classificacao/"))
    grupos = tabela.get("grupos") or [{"classificacao": tabela.get("classificacao", [])}]
    limite = liga.get("classificados_por_grupo")
    times = []
    for grupo in grupos:
        for e in grupo.get("classificacao", []):
            t = {
                "id": int(e["equipe_id"]),
                "nome": e["nome_popular"],
                "nome_curto": e.get("sigla"),
                "cor1": None,
                "cor2": None,
                "jogadores": [],
            }
            # Série D: quem não passou da primeira fase fica logo abaixo da divisão.
            if limite and int(e.get("ordem", 0)) > limite:
                t["divisao"] = liga["divisao"] + 1
            times.append(t)
    return times


def coletar_liga_ge_v2(liga, html):
    """Modelo de página mais novo do ge (ex.: Capixaba, Pernambucano): a tabela
    de todas as fases vem num JSON dentro de <script id="tabela-context">."""
    bloco = re.search(r'<script id="tabela-context" type="application/json">(.*?)</script>', html, re.S).group(1)
    dados = json.loads(bloco)
    fases = dados["getStandingData"]["body"]["standings"]["multisportStandings"]
    primeira = min(fases, key=lambda f: f.get("order", 0))
    limite = liga.get("classificados_por_grupo")
    times = []
    for tabela in primeira.get("standing", []):
        for linha in tabela.get("standings") or tabela.get("ratings") or []:
            equipe = (linha.get("contestant") or {}).get("contestantData") or {}
            if equipe.get("__typename") != "Team":
                continue
            t = {
                "id": int(equipe["id"]),
                "nome": equipe.get("popularName") or equipe.get("name"),
                "nome_curto": equipe.get("abbreviation"),
                "cor1": None,
                "cor2": None,
                "jogadores": [],
            }
            if limite and int(linha.get("order", 0)) > limite:
                t["divisao"] = liga["divisao"] + 1
            times.append(t)
    return times


def listar_ligas(config):
    """Todas as ligas configuradas, com a fonte de cada uma."""
    return [dict(l, fonte="espn") for l in config.get("espn", [])] + [dict(l, fonte="ge") for l in config.get("ge", [])]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ligas", help="coleta só estas ligas (códigos da ESPN separados por vírgula)")
    parser.add_argument("--saida", default=str(PASTA / "dados_coletados.json"))
    args = parser.parse_args()
    filtro = set(args.ligas.split(",")) if args.ligas else None

    config = json.loads((PASTA / "ligas.json").read_text(encoding="utf-8"))
    paises = {nome: int(codigo) for codigo, nome in carregar_tabela("paises_brasfoot.tsv").items()}
    nacionalidades = carregar_tabela("nacionalidades.tsv")
    resultado = {"gerado_em": datetime.now().isoformat(timespec="seconds"), "ligas": []}
    erros = []
    sem_pais = set()

    ligas = [l for l in listar_ligas(config) if not filtro or l["codigo"] in filtro]
    for n, liga in enumerate(ligas, 1):
        for p in [liga["pais"]] + liga.get("paises_extras", []):
            if p not in paises:
                raise SystemExit(f"País '{p}' (liga {liga['codigo']}) não existe no Brasfoot; veja paises_brasfoot.tsv")
        try:
            if liga["fonte"] == "ge":
                times = coletar_liga_ge(liga)
            else:
                times = coletar_liga(liga, paises, nacionalidades, sem_pais)
        except Exception as e:
            erros.append(f"{liga['codigo']}: {e}")
            print(f"[{n}/{len(ligas)}] {liga['nome']}: ERRO {e}", flush=True)
            continue
        total = sum(len(t["jogadores"]) for t in times)
        abaixo = sum(1 for t in times if "divisao" in t)
        print(f"[{n}/{len(ligas)}] {liga['nome']} ({liga['pais']}): {len(times)} times, {total} jogadores"
              + (f" ({abaixo} eliminados na primeira fase ficam na divisão de baixo)" if abaixo else ""), flush=True)
        resultado["ligas"].append({
            "codigo": liga["codigo"],
            "nome": liga["nome"],
            "pais": paises[liga["pais"]],
            "paises_extras": [paises[p] for p in liga.get("paises_extras", [])],
            "divisao": liga["divisao"],
            "estadual": liga.get("estadual"),
            "times": times,
        })

    resultado["erros"] = erros
    resultado["nacionalidades_sem_pais"] = sorted(sem_pais)
    Path(args.saida).write_text(json.dumps(resultado, ensure_ascii=False, indent=1), encoding="utf-8")
    total_times = sum(len(l["times"]) for l in resultado["ligas"])
    total_jog = sum(len(t["jogadores"]) for l in resultado["ligas"] for t in l["times"])
    print(f"\nPronto: {len(resultado['ligas'])} ligas, {total_times} times, {total_jog} jogadores -> {args.saida}")
    if sem_pais:
        print(f"Nacionalidades sem país no Brasfoot (acrescente em nacionalidades.tsv): {', '.join(sorted(sem_pais))}")
    if erros:
        print(f"{len(erros)} liga(s) com erro: {'; '.join(erros)}")


if __name__ == "__main__":
    sys.exit(main())
