# Automatio for Cytoscape

Ask an AI agent about the nodes or edges you selected in [Cytoscape](https://cytoscape.org). The agent runs on a large language model (LLM) at [automatio.ai](https://automatio.ai): what you send is processed by that LLM, and its answer can be wrong. The app itself connects to no LLM provider and needs no model key, only an API key of automatio.ai.

The agent searches the web and reads pages. Its answer, with links to the sources, appears in the results panel. It can also find one value per node and write it to the node table, for a style or a filter.

For example:

- "What do these have in common? Link a source for each point."
- "Which medicine approved by the FDA inhibits each of these proteins directly? Name the one that was approved first."
- "What is published about these links? Name the strongest evidence for each one."

![An answer, and its values in the node table](docs/answer.png)

The question in the picture was asked about seven proteins. The values and their sources are in the two new columns "first medicine" and "first medicine source".

## Set up

1. In Cytoscape, 3.10 or later, open Apps, App Store and install Automatio. Or download the jar from the [releases](https://github.com/automatio-co/automatio-cytoscape/releases) and put it in the folder `CytoscapeConfiguration/3/apps/installed` in your home folder before you start Cytoscape.
2. Make an API key at [automatio.ai, Integrations, API Keys](https://automatio.ai/integrations?tab=api-keys) and tick "Agent runs". "Max credits per job" limits what one question can spend.
3. Choose Apps, Ask Automatio... and enter the key.

You need an account at automatio.ai. It is free to start: 1,000 credits, no card. Paid plans start at $18 a month. The question in the picture cost 218 credits.

## Use it

1. Select nodes or edges and choose Apps, Ask Automatio..., or right-click a node or an edge and choose Apps, Ask Automatio About the Selected Nodes...
2. Choose an example or write a question. "Names from column" decides which column the names come from, for example gene symbols or UniProt IDs.
3. To fill a column, tick "Ask for one value per node" and name the column. One question can fill up to 50 nodes.
4. Press Ask. An answer usually takes a few minutes; you can go on working. A question also goes on when Cytoscape is closed and started again.
5. "Write to node table" puts the values in your column and the links in a second one. Nothing is written before you press it. When every value is a number, the column is a column of numbers.

![The question and everything of the network that is sent](docs/question.png)

### From a script

The command `automatio ask` waits for the answer and returns it as Markdown, for example with [py4cytoscape](https://py4cytoscape.readthedocs.io):

```python
import py4cytoscape as p4c

p4c.commands_post('automatio ask question="What do these have in common?" names="BRCA1,RAD51,PALB2"')
```

Over CyREST: `POST http://localhost:1234/v1/commands/automatio/ask` with `{"question": "...", "names": "BRCA1,RAD51,PALB2"}`. The API key is the one from the settings.

## What is sent, and where

- Your question, the names shown in the dialog, a short instruction ([Goal.java](src/main/java/ai/automatio/cytoscape/internal/Goal.java)) and your API key go to `https://automatio.ai`, and to no other server. Nothing is sent before you press Ask. No other column, edge or attribute is sent.
- Do not send names that identify a patient, or unpublished results you may not share.
- The requests use the proxy settings of Cytoscape.
- The key and the last 50 questions are kept as plain text in `CytoscapeConfiguration/app-data/ai.automatio.cytoscape/questions.json` in your home folder. Empty the field in the settings to remove the key.
- Pictures in an answer become links, so showing it loads nothing.
- The app itself collects no usage data. Privacy policy of the service: https://automatio.ai/privacy

The answers are written by an LLM. Check them, and cite the sources, not the answer.

## When something goes wrong

| Message | What to do |
|---|---|
| The API key is wrong or was deleted | Enter a new one in the settings. |
| This API key may not start the agent | Make a key with "Agent runs" ticked. |
| Cytoscape could not reach automatio.ai | Check Edit, Preferences, Proxy Settings. The app tries again every 30 seconds; remove the question to stop. |
| The answer has no table with values | Ask again, or copy the values by hand. |

Other problems: [open an issue](https://github.com/automatio-co/automatio-cytoscape/issues) or write to support@automatio.ai.

## Development

Needs a JDK, 17 or later.

```sh
./gradlew build    # build/libs/automatio-cytoscape-1.0.0.jar, with the unit tests
```

`node e2e/run.mjs` uses the app in the real window of Cytoscape 3.10.5, with a server on this computer in the place of automatio.ai. It needs Cytoscape for Linux, a JDK 17, a screen (`xvfb-run` is enough) and `openssl`; see [CI](.github/workflows/ci.yml). The app was tested on Linux, not on Windows or macOS.

The app is made by Automatio, not by the Cytoscape team. Most of the code was written with an AI assistant and tested as described here.

## License

[MIT](LICENSE). The jar also contains the libraries in [THIRD-PARTY.txt](THIRD-PARTY.txt).
