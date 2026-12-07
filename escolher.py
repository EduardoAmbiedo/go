"""Janela para escolher as ligas e os times a atualizar e rodar a atualização.

Uso: python escolher.py   (ou dê dois cliques em "Atualizar times.bat")
"""
import json
import os
import queue
import shutil
import subprocess
import sys
import threading
import tkinter as tk
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tkinter import messagebox, ttk

PASTA = Path(__file__).resolve().parent
sys.path.insert(0, str(PASTA))
import coletar  # noqa: E402  (mesma pasta)
JOGO = PASTA.parent.parent
ESPN = "https://site.api.espn.com/apis/site/v2/sports/soccer"
SELECAO = PASTA / "selecao.json"
TIMES_CACHE = PASTA / "times_espn.json"

MARCADO, VAZIO, PARCIAL = "☑", "☐", "◪"
MARCA = ".gerado_pelo_atualizador"  # arquivo que o gravador põe nas pastas que ele gera


def ler_json(caminho, padrao):
    try:
        return json.loads(caminho.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return padrao


class Janela:
    def __init__(self, raiz):
        self.raiz = raiz
        raiz.title("Atualizador de times do Brasfoot")
        raiz.geometry("900x680")

        self.ligas = coletar.listar_ligas(json.loads((PASTA / "ligas.json").read_text(encoding="utf-8")))
        self.por_codigo = {l["codigo"]: l for l in self.ligas}
        self.times = self.carregar_times()                # codigo -> [{"id", "nome"}]
        sel = ler_json(SELECAO, None)
        if sel is None:
            self.ligas_marcadas = {l["codigo"] for l in self.ligas}
            self.excluidos = set()
        else:
            self.ligas_marcadas = set(sel.get("ligas", [])) & set(self.por_codigo)
            self.excluidos = set(sel.get("times_excluidos", []))
        self.fila = queue.Queue()
        self.rodando = False

        topo = ttk.Frame(raiz, padding=(10, 8))
        topo.pack(fill="x")
        ttk.Label(topo, text="Buscar:").pack(side="left")
        self.busca = tk.StringVar()
        self.busca.trace_add("write", lambda *_: self.montar_arvore())
        ttk.Entry(topo, textvariable=self.busca, width=28).pack(side="left", padx=(4, 12))
        ttk.Button(topo, text="Marcar tudo", command=self.marcar_tudo).pack(side="left")
        ttk.Button(topo, text="Desmarcar tudo", command=self.desmarcar_tudo).pack(side="left", padx=4)
        ttk.Button(topo, text="Buscar lista de times", command=self.buscar_times).pack(side="left", padx=(12, 0))

        ttk.Label(raiz, padding=(10, 0), foreground="#555",
                  text="Clique na caixa para marcar ou desmarcar um país, uma liga ou um time. Times desmarcados "
                       "mantêm o elenco atual, mas continuam contando para as divisões.",
                  wraplength=860).pack(fill="x")

        meio = ttk.Frame(raiz, padding=(10, 6))
        meio.pack(fill="both", expand=True)
        self.arvore = ttk.Treeview(meio, show="tree", selectmode="none")
        barra = ttk.Scrollbar(meio, orient="vertical", command=self.arvore.yview)
        self.arvore.configure(yscrollcommand=barra.set)
        self.arvore.pack(side="left", fill="both", expand=True)
        barra.pack(side="right", fill="y")
        self.arvore.bind("<Button-1>", self.clique)

        baixo = ttk.Frame(raiz, padding=(10, 4))
        baixo.pack(fill="x")
        self.resumo = ttk.Label(baixo)
        self.resumo.pack(side="left")
        self.botao = ttk.Button(baixo, text="Atualizar selecionados", command=self.atualizar)
        self.botao.pack(side="right")
        ttk.Button(baixo, text="Abrir relatório", command=lambda: self.abrir(PASTA / "relatorio.txt")).pack(side="right", padx=4)
        ttk.Button(baixo, text="Abrir pasta gerada", command=lambda: self.abrir(JOGO / "teams_atualizado")).pack(side="right")
        ttk.Button(baixo, text="Voltar ao original", command=self.voltar_original).pack(side="right", padx=(12, 4))
        ttk.Button(baixo, text="Usar no jogo", command=self.usar_no_jogo).pack(side="right")

        self.saida = tk.Text(raiz, height=9, state="disabled", font=("Consolas", 9))
        self.saida.pack(fill="x", padx=10, pady=(0, 10))

        self.montar_arvore()
        self.raiz.after(150, self.ler_fila)

    # ------------------------------------------------------------ dados

    def carregar_times(self):
        times = ler_json(TIMES_CACHE, {})
        coletados = ler_json(PASTA / "dados_coletados.json", {})
        for liga in coletados.get("ligas", []):
            times.setdefault(liga["codigo"], [{"id": t["id"], "nome": t["nome"]} for t in liga["times"]
                                              if not t["nome"].startswith("TBD")])
        return times

    def buscar_times(self):
        def tarefa():
            self.escrever("Buscando a lista de times de cada liga na ESPN...")

            def uma(liga):
                if liga["fonte"] == "ge":
                    return liga["codigo"], [{"id": t["id"], "nome": t["nome"]} for t in coletar.coletar_liga_ge(liga)]
                with urllib.request.urlopen(f"{ESPN}/{liga['codigo']}/teams", timeout=30) as r:
                    dados = json.load(r)
                ligas = dados.get("sports", [{}])[0].get("leagues", [])
                itens = ligas[0].get("teams", []) if ligas else []
                return liga["codigo"], [{"id": int(i["team"]["id"]), "nome": i["team"]["displayName"]}
                                        for i in itens if not i["team"]["displayName"].startswith("TBD")]

            with ThreadPoolExecutor(8) as ex:
                for codigo, lista in ex.map(uma, self.ligas):
                    self.times[codigo] = lista
            TIMES_CACHE.write_text(json.dumps(self.times, ensure_ascii=False), encoding="utf-8")
            self.escrever(f"Lista de times atualizada ({sum(len(v) for v in self.times.values())} times).")
            self.fila.put(("arvore", None))

        threading.Thread(target=tarefa, daemon=True).start()

    def salvar_selecao(self):
        SELECAO.write_text(json.dumps({"ligas": sorted(self.ligas_marcadas), "times_excluidos": sorted(self.excluidos)},
                                      ensure_ascii=False, indent=1), encoding="utf-8")

    # ------------------------------------------------------------ árvore

    def estado_liga(self, codigo):
        if codigo not in self.ligas_marcadas:
            return VAZIO
        times = self.times.get(codigo, [])
        if any(f"{codigo}:{t['id']}" in self.excluidos for t in times):
            return PARCIAL
        return MARCADO

    def montar_arvore(self):
        abertos = {i for i in self.todos_itens() if self.arvore.item(i, "open")}
        self.arvore.delete(*self.arvore.get_children())
        filtro = self.busca.get().strip().lower()
        paises = {}
        for l in self.ligas:
            paises.setdefault(self.grupo(l), []).append(l)
        for pais in sorted(paises):
            ligas_visiveis = []
            for l in paises[pais]:
                nomes = [t["nome"] for t in self.times.get(l["codigo"], [])]
                if not filtro or filtro in pais.lower() or filtro in l["nome"].lower() \
                        or any(filtro in n.lower() for n in nomes):
                    ligas_visiveis.append(l)
            if not ligas_visiveis:
                continue
            estados = {self.estado_liga(l["codigo"]) for l in paises[pais]}
            marca = estados.pop() if len(estados) == 1 else PARCIAL
            id_pais = f"p:{pais}"
            self.arvore.insert("", "end", id_pais, text=f"{marca}  {pais}", open=bool(filtro) or id_pais in abertos)
            for l in sorted(ligas_visiveis, key=lambda x: x["divisao"]):
                codigo = l["codigo"]
                times = self.times.get(codigo, [])
                id_liga = f"l:{codigo}"
                rotulo = f"{self.estado_liga(codigo)}  {l['nome']}  (divisão {l['divisao']}"
                rotulo += f", {len(times)} times)" if times else ")"
                self.arvore.insert(id_pais, "end", id_liga, text=rotulo, open=bool(filtro) or id_liga in abertos)
                if not times:
                    self.arvore.insert(id_liga, "end", f"x:{codigo}", text="(use \"Buscar lista de times\" para ver os times)")
                for t in sorted(times, key=lambda x: x["nome"]):
                    if filtro and filtro not in t["nome"].lower() and filtro not in l["nome"].lower() and filtro not in pais.lower():
                        continue
                    chave = f"{codigo}:{t['id']}"
                    marcado = codigo in self.ligas_marcadas and chave not in self.excluidos
                    self.arvore.insert(id_liga, "end", f"t:{chave}", text=f"{MARCADO if marcado else VAZIO}  {t['nome']}")
        self.atualizar_resumo()

    def todos_itens(self):
        pilha, itens = list(self.arvore.get_children()), []
        while pilha:
            i = pilha.pop()
            itens.append(i)
            pilha.extend(self.arvore.get_children(i))
        return itens

    def clique(self, evento):
        item = self.arvore.identify_row(evento.y)
        if not item or self.arvore.identify_element(evento.x, evento.y) == "Treeitem.indicator":
            return
        tipo, _, resto = item.partition(":")
        if tipo == "p":
            ligas = [l["codigo"] for l in self.ligas if self.grupo(l) == resto]
            if all(self.estado_liga(c) == MARCADO for c in ligas):
                self.ligas_marcadas -= set(ligas)
            else:
                for c in ligas:
                    self.marcar_liga(c)
        elif tipo == "l":
            if self.estado_liga(resto) == MARCADO:
                self.ligas_marcadas.discard(resto)
            else:
                self.marcar_liga(resto)
        elif tipo == "t":
            codigo = resto.split(":")[0]
            if codigo not in self.ligas_marcadas:
                # Marcar um time de uma liga desmarcada: só ele fica marcado.
                self.ligas_marcadas.add(codigo)
                self.excluidos |= {f"{codigo}:{t['id']}" for t in self.times.get(codigo, [])}
                self.excluidos.discard(resto)
            elif resto in self.excluidos:
                self.excluidos.discard(resto)
            else:
                self.excluidos.add(resto)
        else:
            return
        self.salvar_selecao()
        self.montar_arvore()

    @staticmethod
    def grupo(liga):
        """Nó da árvore: o país, ou "<país> - Estaduais" para os estaduais."""
        return liga["pais"] + (" - Estaduais" if liga.get("estadual") else "")

    def marcar_liga(self, codigo):
        self.ligas_marcadas.add(codigo)
        self.excluidos = {e for e in self.excluidos if not e.startswith(codigo + ":")}

    def marcar_tudo(self):
        self.ligas_marcadas = set(self.por_codigo)
        self.excluidos = set()
        self.salvar_selecao()
        self.montar_arvore()

    def desmarcar_tudo(self):
        self.ligas_marcadas = set()
        self.salvar_selecao()
        self.montar_arvore()

    def atualizar_resumo(self):
        n_times = sum(1 for c in self.ligas_marcadas for t in self.times.get(c, [])
                      if f"{c}:{t['id']}" not in self.excluidos)
        self.resumo.config(text=f"{len(self.ligas_marcadas)} liga(s) e {n_times} time(s) selecionados")

    # ------------------------------------------------------------ execução

    def atualizar(self):
        if self.rodando:
            return
        if not self.ligas_marcadas:
            messagebox.showinfo("Atualizador", "Marque pelo menos uma liga.")
            return
        self.rodando = True
        self.botao.config(state="disabled")
        threading.Thread(target=self.rodar, daemon=True).start()

    def rodar(self):
        try:
            ligas = ",".join(c for c in (l["codigo"] for l in self.ligas) if c in self.ligas_marcadas)
            self.escrever("1/2 Baixando times e elencos da ESPN...")
            self.processo([sys.executable, "-I", str(PASTA / "coletar.py"), "--ligas", ligas], PASTA)

            # Times escolhidos, já com os ids da coleta que acabou de rodar.
            coletados = ler_json(PASTA / "dados_coletados.json", {"ligas": []})
            argumentos = []
            if self.excluidos:
                escolhidos = [f"{l['codigo']}:{t['id']}" for l in coletados["ligas"] for t in l["times"]
                              if f"{l['codigo']}:{t['id']}" not in self.excluidos]
                arquivo = PASTA / "times_escolhidos.txt"
                arquivo.write_text("\n".join(escolhidos) + "\n", encoding="utf-8")
                argumentos = [str(arquivo)]

            self.escrever("2/2 Gerando a pasta teams_atualizado...")
            base = self.pasta_base()
            self.escrever(f"   base: {base}")
            classpath = os.pathsep.join([str(PASTA / "java" / "classes"), str(PASTA.parent / "original.jar")])
            self.processo(["java", "-Xmx2g", "-cp", classpath, "Atualizar", str(PASTA / "dados_coletados.json"),
                           base, "teams_atualizado", str(PASTA / "relatorio.txt"),
                           str(PASTA / "correspondencias.tsv")] + argumentos, JOGO)
            self.escrever("Pronto! Confira o relatório antes de usar a pasta teams_atualizado.")
        except Exception as e:
            self.escrever(f"ERRO: {e}")
        finally:
            self.fila.put(("fim", None))

    def processo(self, comando, pasta):
        ambiente = dict(os.environ, PYTHONIOENCODING="utf-8", JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8")
        p = subprocess.Popen(comando, cwd=pasta, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=ambiente,
                             creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        for linha in p.stdout:
            texto = linha.decode("utf-8", errors="replace").rstrip()
            if texto and not texto.startswith("Picked up JAVA_TOOL_OPTIONS"):
                self.escrever(texto)
        if p.wait() != 0:
            raise RuntimeError(f"o comando terminou com erro ({p.returncode})")

    def escrever(self, texto):
        self.fila.put(("texto", texto))

    def ler_fila(self):
        while not self.fila.empty():
            tipo, valor = self.fila.get()
            if tipo == "texto":
                self.saida.config(state="normal")
                self.saida.insert("end", valor + "\n")
                self.saida.see("end")
                self.saida.config(state="disabled")
            elif tipo == "arvore":
                self.montar_arvore()
            elif tipo == "fim":
                self.rodando = False
                self.botao.config(state="normal")
        self.raiz.after(150, self.ler_fila)

    # ------------------------------------------------------------ troca de pastas

    @staticmethod
    def gerada(pasta):
        return (pasta / MARCA).exists()

    def pasta_base(self):
        """A atualização sempre parte dos times originais: se "teams" é uma pasta
        gerada (já em uso no jogo), os originais estão em "teams_original"."""
        if self.gerada(JOGO / "teams") and (JOGO / "teams_original").exists():
            return "teams_original"
        return "teams"

    def usar_no_jogo(self):
        teams, original, nova = JOGO / "teams", JOGO / "teams_original", JOGO / "teams_atualizado"
        if not self.gerada(nova):
            messagebox.showinfo("Atualizador", "Ainda não há uma pasta teams_atualizado gerada. Rode a atualização primeiro.")
            return
        try:
            if self.gerada(teams):
                if not messagebox.askyesno("Usar no jogo", "Substituir os times atualizados em uso pelos novos?\n"
                                                           "(Feche o Brasfoot antes. Os originais continuam em teams_original.)"):
                    return
                shutil.rmtree(teams)
            elif original.exists():
                messagebox.showwarning("Usar no jogo", "Já existe uma pasta teams_original e a pasta teams não foi gerada pelo "
                                                       "atualizador. Confira as pastas à mão antes de trocar.")
                return
            else:
                if not messagebox.askyesno("Usar no jogo", "Guardar os times originais em teams_original e passar a usar os "
                                                           "atualizados?\n(Feche o Brasfoot antes.)"):
                    return
                teams.rename(original)
            nova.rename(teams)
            messagebox.showinfo("Usar no jogo", "Pronto: o jogo agora usa os times atualizados. Comece um jogo novo.")
        except OSError as e:
            messagebox.showerror("Usar no jogo", f"Não consegui trocar as pastas (o Brasfoot está aberto?):\n{e}")

    def voltar_original(self):
        teams, original, nova = JOGO / "teams", JOGO / "teams_original", JOGO / "teams_atualizado"
        if not original.exists():
            messagebox.showinfo("Voltar ao original", "O jogo já está usando os times originais.")
            return
        if not self.gerada(teams):
            messagebox.showwarning("Voltar ao original", "A pasta teams não foi gerada pelo atualizador. Confira as pastas à mão.")
            return
        if not messagebox.askyesno("Voltar ao original", "Voltar a usar os times originais?\n(Feche o Brasfoot antes.)"):
            return
        try:
            if nova.exists():
                shutil.rmtree(teams)
            else:
                teams.rename(nova)
            original.rename(teams)
            messagebox.showinfo("Voltar ao original", "Pronto: o jogo voltou a usar os times originais.")
        except OSError as e:
            messagebox.showerror("Voltar ao original", f"Não consegui trocar as pastas (o Brasfoot está aberto?):\n{e}")

    def abrir(self, caminho):
        if caminho.exists():
            os.startfile(caminho)
        else:
            messagebox.showinfo("Atualizador", f"{caminho.name} ainda não existe. Rode a atualização primeiro.")


if __name__ == "__main__":
    raiz = tk.Tk()
    Janela(raiz)
    raiz.mainloop()
